package com.mkservice.mkoperation.service;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class RecoveryMailSettingsTest {
    MockEnvironment configured(){return new MockEnvironment().withProperty("MKOP_MAIL_ENABLED","true").withProperty("MKOP_SMTP_HOST","smtp.example.invalid").withProperty("MKOP_SMTP_USERNAME","fixture@example.invalid").withProperty("MKOP_SMTP_PASSWORD","only-a-test-fixture").withProperty("MKOP_MAIL_FROM","fixture@example.invalid").withProperty("MKOP_PUBLIC_ORIGIN","https://central.example.invalid").withProperty("mkoperation.security.mfa-key","AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");}
    @Test void disabledByDefaultDoesNotRequireAnyCredentials(){var settings=new RecoveryMailSettings(new MockEnvironment());assertFalse(settings.enabled());assertEquals(0,settings.queueKey().length);}
    @Test void requiresTrustedHttpsOriginAndRejectsHeaderInjection(){for(String url:List.of("http://example.invalid","https://u:p@example.invalid","https://example.invalid/evil","https://example.invalid?redirect=x","https://example.invalid/#fragment"))assertThrows(IllegalStateException.class,()->new RecoveryMailSettings(configured().withProperty("MKOP_PUBLIC_ORIGIN",url)));assertThrows(IllegalStateException.class,()->new RecoveryMailSettings(configured().withProperty("MKOP_MAIL_FROM","a@example.invalid\r\nBcc:x@example.invalid")));}
    @Test void queueKeyIsDeterministicSeparatedFromMfaAndNeverExposedByToString(){var settings=new RecoveryMailSettings(configured());assertEquals(32,settings.queueKey().length);assertArrayEquals(settings.queueKey(),new RecoveryMailSettings(configured()).queueKey());assertFalse(Arrays.equals(new byte[32],settings.queueKey()));assertFalse(settings.toString().contains(settings.password()));}
    @Test void enabledRequiresSecurityKeyAndValidPort(){assertThrows(IllegalStateException.class,()->new RecoveryMailSettings(configured().withProperty("mkoperation.security.mfa-key","")));assertThrows(IllegalStateException.class,()->new RecoveryMailSettings(configured().withProperty("MKOP_SMTP_PORT","0")));}
    @Test void transportNeverAuthenticatesOrSendsMailWhenStartTlsIsUnavailable()throws Exception{
        try(var server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){
            server.setSoTimeout(7000);var commands=new CopyOnWriteArrayList<String>();var executor=Executors.newSingleThreadExecutor();
            Future<?> handler=executor.submit(()->{try(var socket=server.accept()){socket.setSoTimeout(7000);var input=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.US_ASCII));var output=new PrintWriter(socket.getOutputStream(),true,StandardCharsets.US_ASCII);output.println("220 fake.example.invalid ESMTP");String line;while((line=input.readLine())!=null){commands.add(line.split(" ")[0]);if(line.startsWith("EHLO")||line.startsWith("HELO"))output.println("250 fake.example.invalid");else if(line.startsWith("QUIT")){output.println("221 bye");break;}else output.println("500 rejected");}}catch(IOException ignored){}});
            try{var settings=new RecoveryMailSettings(configured().withProperty("MKOP_SMTP_HOST",server.getInetAddress().getHostAddress()).withProperty("MKOP_SMTP_PORT",Integer.toString(server.getLocalPort())));assertThrows(Exception.class,()->new RecoveryMailTransport(settings).send("recipient@example.invalid","Fixture","Fixture"));handler.get(8,TimeUnit.SECONDS);assertTrue(commands.contains("EHLO"));assertFalse(commands.contains("AUTH"));assertFalse(commands.contains("MAIL"));assertFalse(commands.contains("DATA"));}finally{executor.shutdownNow();}
        }
    }
}

