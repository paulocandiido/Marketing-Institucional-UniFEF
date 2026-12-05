package com.mkservice.mkoperation.service;

import java.net.URI;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Optional SMTP settings. Secrets are supplied through the existing environment/configtree mechanism. */
@Component
public final class RecoveryMailSettings {
    private final boolean enabled,implicitTls;
    private final String host,username,password,from,origin;
    private final int port;
    private final byte[] queueKey;
    public RecoveryMailSettings(Environment env){
        enabled=Boolean.parseBoolean(env.getProperty("MKOP_MAIL_ENABLED","false"));
        implicitTls=Boolean.parseBoolean(env.getProperty("MKOP_SMTP_IMPLICIT_TLS","false"));
        host=env.getProperty("MKOP_SMTP_HOST","").strip();username=env.getProperty("MKOP_SMTP_USERNAME","").strip();
        password=env.getProperty("MKOP_SMTP_PASSWORD","");from=env.getProperty("MKOP_MAIL_FROM","").strip();
        origin=env.getProperty("MKOP_PUBLIC_ORIGIN","").strip();
        int value=0;try{value=Integer.parseInt(env.getProperty("MKOP_SMTP_PORT",implicitTls?"465":"587"));}catch(Exception ignored){}port=value;
        queueKey=enabled?derive(env.getProperty("mkoperation.security.mfa-key","")):new byte[0];
        if(enabled){
            try{URI url=URI.create(origin);
                if(!host.matches("[A-Za-z0-9.-]{1,253}")||port<1||port>65535||username.isBlank()||username.length()>254||password.isBlank()
                        ||!validAddress(from)||!"https".equals(url.getScheme())||url.getHost()==null||url.getRawUserInfo()!=null||url.getRawQuery()!=null||url.getRawFragment()!=null
                        ||!(url.getRawPath().isEmpty()||url.getRawPath().equals("/")))throw new IllegalArgumentException();
            }catch(Exception invalid){throw new IllegalStateException("Configuração do envio de recuperação inválida. Confira SMTP, remetente e origem HTTPS, sem divulgar segredos.");}
        }
    }
    public boolean enabled(){return enabled;}
    public String host(){return host;}public int port(){return port;}public String username(){return username;}
    public String password(){return password;}public String from(){return from;}public boolean implicitTls(){return implicitTls;}
    public String origin(){return enabled?URI.create(origin).resolve("/").toString().replaceAll("/$",""):"";}
    public byte[] queueKey(){return queueKey.clone();}
    public static boolean validAddress(String value){return value!=null&&value.length()<=254&&value.matches("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?\\.[A-Za-z]{2,63}");}
    // HKDF-SHA256 separates the mail queue from the existing MFA encryption purpose (RFC 5869).
    private static byte[] derive(String encoded){
        byte[] master=null,prk=null;try{
            master=Base64.getDecoder().decode(encoded);if(master.length!=32)throw new IllegalArgumentException();
            Mac hmac=Mac.getInstance("HmacSHA256");hmac.init(new SecretKeySpec("unifef-recovery-mail-hkdf-v1".getBytes(java.nio.charset.StandardCharsets.UTF_8),"HmacSHA256"));prk=hmac.doFinal(master);
            hmac.init(new SecretKeySpec(prk,"HmacSHA256"));return hmac.doFinal("encrypted-outbox-v1\u0001".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }catch(Exception invalid){throw new IllegalStateException("O envio por e-mail exige a chave de segurança do ambiente já utilizada pelo sistema.");}
        finally{if(master!=null)Arrays.fill(master,(byte)0);if(prk!=null)Arrays.fill(prk,(byte)0);}
    }
    @Override public String toString(){return "RecoveryMailSettings[enabled="+enabled+", secrets=redacted]";}
}
