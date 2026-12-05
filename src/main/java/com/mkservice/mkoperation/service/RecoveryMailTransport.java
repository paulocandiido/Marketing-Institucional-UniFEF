package com.mkservice.mkoperation.service;

import org.springframework.mail.javamail.*;
import org.springframework.stereotype.Component;

@Component
public class RecoveryMailTransport {
    private final RecoveryMailSettings settings;
    public RecoveryMailTransport(RecoveryMailSettings settings){this.settings=settings;}
    public void send(String recipient,String subject,String text)throws Exception{
        if(!settings.enabled()||!RecoveryMailSettings.validAddress(recipient))throw new IllegalStateException("Envio indisponível.");
        var smtp=new JavaMailSenderImpl();smtp.setHost(settings.host());smtp.setPort(settings.port());smtp.setUsername(settings.username());smtp.setPassword(settings.password());
        var properties=smtp.getJavaMailProperties();properties.setProperty("mail.smtp.auth","true");
        properties.setProperty("mail.smtp.connectiontimeout","5000");properties.setProperty("mail.smtp.timeout","5000");properties.setProperty("mail.smtp.writetimeout","5000");
        properties.setProperty("mail.smtp.ssl.checkserveridentity","true");properties.setProperty("mail.smtp.ssl.protocols","TLSv1.2 TLSv1.3");
        properties.setProperty("mail.smtp.ssl.enable",Boolean.toString(settings.implicitTls()));
        properties.setProperty("mail.smtp.starttls.enable",Boolean.toString(!settings.implicitTls()));properties.setProperty("mail.smtp.starttls.required",Boolean.toString(!settings.implicitTls()));
        var message=smtp.createMimeMessage();var helper=new MimeMessageHelper(message,false,"UTF-8");
        helper.setFrom(new jakarta.mail.internet.InternetAddress(settings.from(),"UniFEF Comunica","UTF-8"));helper.setTo(recipient);helper.setSubject(subject);helper.setText(text,false);smtp.send(message);
    }
}
