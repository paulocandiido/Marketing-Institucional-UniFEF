package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.dto.PasswordRecoveryDtos.*;
import com.mkservice.mkoperation.repository.*;
import com.mkservice.mkoperation.repository.PasswordRecoveryStore.Link;
import com.mkservice.mkoperation.security.CurrentActor;
import com.mkservice.mkoperation.security.PasswordPolicy;
import com.mkservice.mkoperation.security.LoginAttemptLimiter;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class PasswordRecoveryService {
    private final UserRepository users;
    private final PasswordRecoveryStore links;
    private final AuditLogRepository audit;
    private final CurrentActor actor;
    private final PasswordEncoder encoder;
    private final EntityManager entities;
    private final ApplicationEventPublisher events;
    private final boolean localDemo;
    private final LoginAttemptLimiter limiter;
    private final SecureRandom random=new SecureRandom();

    public PasswordRecoveryService(UserRepository users,PasswordRecoveryStore links,AuditLogRepository audit,
            CurrentActor actor,PasswordEncoder encoder,EntityManager entities,ApplicationEventPublisher events,
            Environment environment,LoginAttemptLimiter limiter) {
        this.users=users;this.links=links;this.audit=audit;this.actor=actor;this.encoder=encoder;
        this.entities=entities;this.events=events;
        localDemo=environment.acceptsProfiles(Profiles.of("local-demo"));
        this.limiter=limiter;
    }

    public Issued issue(UUID userId) {
        User current=actor.requireManagement();long issuerVersion=current.getAccessVersion();
        lockUsers(userId,current.getId());
        User issuer=users.findById(current.getId()).orElseThrow(PasswordRecoveryService::invalid);
        if(!issuer.hasSystemAccess()||issuer.getRole()!=Role.MANAGEMENT||issuer.getAccessVersion()!=issuerVersion)throw invalid();
        User user=users.findById(userId).orElseThrow(PasswordRecoveryService::invalid);
        if(!user.hasSystemAccess())throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Recuperação disponível apenas para contas ativas que já concluíram a ativação.");
        byte[] bytes=new byte[32];random.nextBytes(bytes);
        String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now=Instant.now(),expires=now.plus(Duration.ofHours(1));
        links.issue(userId,hash(token),issuer.getId(),user.getAccessVersion(),issuerVersion,now,expires);
        audit.save(new AuditLog(issuer.getId(),"PASSWORD_RECOVERY_LINK_ISSUED","USER",userId,
                "Link de recuperação emitido com validade de uma hora. A senha atual permanece válida até a troca."));
        return new Issued(userId,"/#/recover-password?token="+token,expires);
    }

    public Preview inspect(String token) {
        Link link=validatedLink(token);User user=recipient(link);
        return new Preview(user.getName(),user.getUsername());
    }
    public record EmailLink(UUID userId,String email,long accessVersion,String recoveryPath,Instant expiresAt){
        @Override public String toString(){return "EmailLink[redacted]";}
    }
    /** Same Direction authorization and exact-version binding as the manual link. */
    public EmailLink issueForEmail(UUID userId){
        Issued issued=issue(userId);User user=users.findById(userId).orElseThrow(PasswordRecoveryService::invalid);
        if(!RecoveryMailSettings.validAddress(user.getEmail()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Confira o e-mail cadastrado antes de solicitar o envio.");
        return new EmailLink(userId,user.getEmail(),user.getAccessVersion(),issued.recoveryPath(),issued.expiresAt());
    }
    @Transactional(readOnly=true)
    public boolean emailLinkAvailable(EmailLink delivery){
        var user=users.findById(delivery.userId());
        if(user.isEmpty()||!user.get().hasSystemAccess()||user.get().getAccessVersion()!=delivery.accessVersion()||!user.get().getEmail().equals(delivery.email())||!delivery.expiresAt().isAfter(Instant.now()))return false;
        String token=delivery.recoveryPath().substring("/#/recover-password?token=".length());
        return links.find(hash(token)).filter(link->link.userId().equals(delivery.userId())&&link.userVersion()==delivery.accessVersion()&&link.usedAt()==null&&link.expiresAt().isAfter(Instant.now()))
                .filter(link->users.findById(link.issuerId()).filter(issuer->issuer.hasSystemAccess()&&issuer.getRole()==Role.MANAGEMENT&&issuer.getAccessVersion()==link.issuerVersion()).isPresent()).isPresent();
    }
    public record PasswordResetNotice(UUID userId,String email,long accessVersion){@Override public String toString(){return "PasswordResetNotice[redacted]";}}

    public void changePassword(ChangePasswordRequest request){
        User initial=actor.requireUser();long version=initial.getAccessVersion();lockUsers(initial.getId(),initial.getId());
        User user=users.findById(initial.getId()).orElseThrow(PasswordRecoveryService::invalid);
        if(!user.hasSystemAccess()||user.getAccessVersion()!=version)throw invalid();
        verifyPassword(user,request.currentPassword());validateNewPassword(user,request.password(),request.passwordConfirmation());
        user.changePasswordHash(encoder.encode(request.password()));users.saveAndFlush(user);
        audit.save(new AuditLog(user.getId(),"USER_PASSWORD_CHANGED","USER",user.getId(),"Senha alterada pela própria pessoa; sessões e chaves anteriores invalidadas."));
        events.publishEvent(new AccessRevokedEvent(user.getId()));
        events.publishEvent(new PasswordResetNotice(user.getId(),user.getEmail(),user.getAccessVersion()));
    }

    public Issued issueEmergency(CurrentPasswordRequest request){
        User initial=actor.requireManagement();long version=initial.getAccessVersion();lockUsers(initial.getId(),initial.getId());
        User user=users.findById(initial.getId()).orElseThrow(PasswordRecoveryService::invalid);
        if(!user.hasSystemAccess()||user.getRole()!=Role.MANAGEMENT||user.getAccessVersion()!=version)throw invalid();
        verifyPassword(user,request.currentPassword());
        byte[] bytes=new byte[32];random.nextBytes(bytes);String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now=Instant.now(),expires=now.plus(Duration.ofDays(365));
        links.issueEmergency(user.getId(),hash(token),version,now,expires);
        audit.save(new AuditLog(user.getId(),"MANAGEMENT_RECOVERY_KEY_ISSUED","USER",user.getId(),"Chave pessoal de emergência substituída, válida por até 365 dias e uso único."));
        return new Issued(user.getId(),"/#/recover-password?token="+token,expires);
    }

    private void verifyPassword(User user,String password){
        if(!limiter.allow("account-security:"+user.getId(),"account-security:"+user.getId()))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Muitas tentativas. Aguarde cinco minutos.");
        if(password==null||password.length()>256||!encoder.matches(password,user.getPasswordHash()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Senha atual incorreta.");
    }
    private void validateNewPassword(User user,String password,String confirmation){
        try{PasswordPolicy.validate(password,localDemo);}
        catch(IllegalArgumentException ex){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,ex instanceof PasswordPolicy.CommonPasswordException ? "Escolha uma senha menos comum." : "Senha fora da política de segurança.");}
        if(!Objects.equals(password,confirmation))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"As senhas não conferem.");
        if(encoder.matches(password,user.getPasswordHash()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Escolha uma senha diferente da atual.");
    }

    public void reset(ResetRequest request) {
        Link link=validatedLink(request.token());User user=recipient(link);
        try{PasswordPolicy.validate(request.password(),localDemo);}
        catch(IllegalArgumentException ex){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,ex instanceof PasswordPolicy.CommonPasswordException ? "Escolha uma senha menos comum." : "Senha fora da política de segurança.");}
        if(!Objects.equals(request.password(),request.passwordConfirmation()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"As senhas não conferem.");
        if(encoder.matches(request.password(),user.getPasswordHash()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Escolha uma senha diferente da atual.");
        if(!(link.emergency()?links.consumeEmergency(user.getId(),link.hash(),Instant.now()):links.consume(user.getId(),link.hash(),Instant.now())))throw invalid();
        user.changePasswordHash(encoder.encode(request.password()));
        users.saveAndFlush(user);
        audit.save(new AuditLog(user.getId(),"USER_PASSWORD_RECOVERED","USER",user.getId(),
                "Senha redefinida por link de uso único. Sessões anteriores encerradas."));
        events.publishEvent(new AccessRevokedEvent(user.getId()));
        events.publishEvent(new PasswordResetNotice(user.getId(),user.getEmail(),user.getAccessVersion()));
    }

    private Link validatedLink(String token) {
        if(token==null||!token.matches("[A-Za-z0-9_-]{43}"))throw invalid();
        Link link=links.find(hash(token)).or(()->links.emergency(hash(token))).orElseThrow(PasswordRecoveryService::invalid);
        if(link.usedAt()!=null||!link.expiresAt().isAfter(Instant.now()))throw invalid();
        return link;
    }
    private User recipient(Link initial) {
        lockUsers(initial.userId(),initial.issuerId());
        Link link=(initial.emergency()?links.emergency(initial.hash()):links.find(initial.hash())).orElseThrow(PasswordRecoveryService::invalid);
        User user=users.findById(link.userId()).orElseThrow(PasswordRecoveryService::invalid);
        User issuer=users.findById(link.issuerId()).orElseThrow(PasswordRecoveryService::invalid);
        if(!user.hasSystemAccess()||user.getAccessVersion()!=link.userVersion()
                ||!issuer.hasSystemAccess()||issuer.getRole()!=Role.MANAGEMENT||issuer.getAccessVersion()!=link.issuerVersion()
                ||link.usedAt()!=null||!link.expiresAt().isAfter(Instant.now()))throw invalid();
        return user;
    }
    private void lockUsers(UUID first,UUID second) {
        // A fixed order also handles two Direction members recovering each other's accounts.
        for(UUID id:new TreeSet<>(List.of(first,second))) {
            User user=users.findLockedById(id).orElseThrow(PasswordRecoveryService::invalid);
            entities.refresh(user,LockModeType.PESSIMISTIC_WRITE);
        }
    }
    private static String hash(String token) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));}
        catch(NoSuchAlgorithmException ex){throw new IllegalStateException("SHA-256 unavailable",ex);}
    }
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,
            "Link inválido, expirado ou já utilizado. Solicite um novo à Direção.");}
}
