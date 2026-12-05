package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.repository.*;
import com.mkservice.mkoperation.security.*;
import jakarta.servlet.http.HttpSession;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class AccountSecurityService {
    private final CurrentActor actor;private final JdbcTemplate jdbc;private final PasswordEncoder encoder;
    private final UserRepository users;private final AuditLogRepository audit;private final ApplicationEventPublisher events;
    private final LoginAttemptLimiter limiter;private final String key;private final SecureRandom random=new SecureRandom();
    public AccountSecurityService(CurrentActor actor,JdbcTemplate jdbc,PasswordEncoder encoder,UserRepository users,
            AuditLogRepository audit,ApplicationEventPublisher events,LoginAttemptLimiter limiter,@Value("${mkoperation.security.mfa-key:}")String key){
        this.actor=actor;this.jdbc=jdbc;this.encoder=encoder;this.users=users;this.audit=audit;this.events=events;this.limiter=limiter;this.key=key;
        if(!key.isBlank()&&keyBytes().length!=32)throw new IllegalStateException("Configure uma chave de 256 bits para MFA.");
    }
    public record Status(boolean available,boolean enabled) { }
    public record Credentials(String currentPassword,String code) { @Override public String toString(){return "Credentials[REDACTED]";} }
    public record Enrollment(String secret,String issuer,String account,Instant expiresAt){@Override public String toString(){return "Enrollment[REDACTED]";}}
    public record RecoveryCodes(List<String> codes){@Override public String toString(){return "RecoveryCodes[REDACTED]";}}
    private record Pending(UUID user,long version,byte[] secret,Instant expires) { }
    private record Factor(byte[] encrypted,long counter,String recovery) { }
    public Status status(){var user=actor.requireUser();return new Status(!key.isBlank(),enabled(user.getId()));}
    public boolean enabled(UUID user){return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM user_second_factors WHERE user_id=?)",Boolean.class,user));}
    private byte[] keyBytes(){try{return Base64.getDecoder().decode(key);}catch(Exception e){throw new IllegalStateException("Chave MFA inválida.");}}
    private byte[] crypt(UUID user,byte[] data,boolean encrypt){
        if(key.isBlank())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Segundo fator indisponível; contate a administração.");
        byte[] material=keyBytes();try{var cipher=Cipher.getInstance("AES/GCM/NoPadding");byte[] nonce=new byte[12];
            if(encrypt)random.nextBytes(nonce);else{if(data.length<29)throw new GeneralSecurityException();System.arraycopy(data,0,nonce,0,12);}
            cipher.init(encrypt?Cipher.ENCRYPT_MODE:Cipher.DECRYPT_MODE,new SecretKeySpec(material,"AES"),new GCMParameterSpec(128,nonce));
            cipher.updateAAD(("mkoperation:mfa:v1:"+user).getBytes(StandardCharsets.UTF_8));
            byte[] result=encrypt?cipher.doFinal(data):cipher.doFinal(data,12,data.length-12);
            return encrypt?ByteBuffer.allocate(12+result.length).put(nonce).put(result).array():result;
        }catch(GeneralSecurityException e){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível acessar o segundo fator.");}
        finally{Arrays.fill(material,(byte)0);}
    }
    private void password(User user,String password){
        if(!limiter.allowSensitive("password",user.getId())||password==null||password.getBytes(StandardCharsets.UTF_8).length>72||!encoder.matches(password,user.getPasswordHash()))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Não foi possível confirmar suas credenciais.");
    }
    public Enrollment begin(Credentials credentials,HttpSession session){
        var user=actor.requireUser();password(user,credentials.currentPassword());if(key.isBlank())throw new ResponseStatusException(HttpStatus.CONFLICT,"A administração precisa configurar a chave MFA do ambiente.");
        if(enabled(user.getId()))throw new ResponseStatusException(HttpStatus.CONFLICT,"O segundo fator já está ativo.");
        byte[] secret=new byte[20];random.nextBytes(secret);Instant expires=Instant.now().plusSeconds(600);
        session.setAttribute("mfa.pending",new Pending(user.getId(),user.getAccessVersion(),secret,expires));
        return new Enrollment(Totp.base32(secret),"UniFEF Comunica",user.getUsername(),expires);
    }
    public RecoveryCodes activate(String code,HttpSession session){
        var user=actor.requireUser();Object stored=session.getAttribute("mfa.pending");
        if(!(stored instanceof Pending p)||!p.user().equals(user.getId())||p.version()!=user.getAccessVersion()||!p.expires().isAfter(Instant.now()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Reinicie a configuração do segundo fator.");
        if(!limiter.allowSensitive("mfa-setup",user.getId()))throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Aguarde antes de tentar novamente.");
        long counter=Totp.verify(p.secret(),code,Instant.now().getEpochSecond(),-1);if(counter<0)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Código inválido ou expirado.");
        var codes=new ArrayList<String>();for(int i=0;i<8;i++){byte[] bytes=new byte[16];random.nextBytes(bytes);codes.add(HexFormat.of().formatHex(bytes));}
        int inserted=jdbc.update("INSERT INTO user_second_factors(user_id,secret_ciphertext,last_counter,recovery_hashes) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",user.getId(),crypt(user.getId(),p.secret(),true),counter,String.join(",",codes.stream().map(AccountSecurityService::hash).toList()));
        if(inserted!=1)throw new ResponseStatusException(HttpStatus.CONFLICT,"Segundo fator já configurado.");
        Arrays.fill(p.secret(),(byte)0);session.removeAttribute("mfa.pending");invalidate(user,"MFA_ENABLED");return new RecoveryCodes(codes);
    }
    public void login(User user,String code){if(enabled(user.getId()))verify(user,code);}
    private void verify(User user,String code){
        if(!limiter.allowSensitive("mfa",user.getId()))throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Aguarde antes de tentar novamente.");
        var factors=jdbc.query("SELECT * FROM user_second_factors WHERE user_id=? FOR UPDATE",(r,n)->new Factor(r.getBytes("secret_ciphertext"),r.getLong("last_counter"),r.getString("recovery_hashes")),user.getId());
        if(factors.isEmpty())return;var factor=factors.get(0);long counter=-1;byte[] secret=crypt(user.getId(),factor.encrypted(),false);
        try{counter=Totp.verify(secret,code,Instant.now().getEpochSecond(),factor.counter());}finally{Arrays.fill(secret,(byte)0);}
        if(counter>=0){jdbc.update("UPDATE user_second_factors SET last_counter=? WHERE user_id=?",counter,user.getId());return;}
        if(code!=null&&code.matches("[a-fA-F0-9]{32}")){
            var hashes=new ArrayList<>(Arrays.asList(factor.recovery().split(",")));if(hashes.remove(hash(code.toLowerCase(Locale.ROOT)))){jdbc.update("UPDATE user_second_factors SET recovery_hashes=? WHERE user_id=?",String.join(",",hashes),user.getId());return;}
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Código inválido, expirado ou já utilizado.");
    }
    public void disable(Credentials credentials){var user=actor.requireUser();password(user,credentials.currentPassword());if(!enabled(user.getId()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Segundo fator não está ativo.");verify(user,credentials.code());jdbc.update("DELETE FROM user_second_factors WHERE user_id=?",user.getId());invalidate(user,"MFA_DISABLED");}
    public void reauthenticate(Credentials credentials,HttpSession session){var user=actor.requireUser();password(user,credentials.currentPassword());login(user,credentials.code());session.setAttribute("reauth.version",user.getAccessVersion());session.setAttribute("reauth.time",Instant.now());}
    public boolean recent(HttpSession session){if(session==null)return false;var user=actor.requireUser();return Objects.equals(session.getAttribute("reauth.version"),user.getAccessVersion())&&session.getAttribute("reauth.time") instanceof Instant time&&time.isAfter(Instant.now().minusSeconds(300));}
    private void invalidate(User user,String action){user.invalidateSessions();users.saveAndFlush(user);audit.save(new AuditLog(user.getId(),action,"USER",user.getId(),"Segundo fator alterado; sessões e confirmações anteriores invalidadas."));events.publishEvent(new AccessRevokedEvent(user.getId()));}
    private static String hash(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException();}}
}
