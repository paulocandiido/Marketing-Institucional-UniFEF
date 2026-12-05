package com.mkservice.mkoperation.bootstrap;

import java.util.Map;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class WindowsServerConfigurationTest {
    @Test void acceptsSecurePreparationWithoutOpeningDatabaseOrNetwork(){
        assertDoesNotThrow(()->WindowsServerConfiguration.validate(configured()));
    }
    @Test void rejectsDemoAndLaboratoryProfiles(){
        for(String profile:new String[]{"local-demo","instagram-lab"}){
            var env=configured();env.setActiveProfiles("windows-server",profile);rejected(env);
        }
    }
    @Test void rejectsRemoteDatabasesTestDatabasesAndEmbeddedCredentials(){
        for(String url:new String[]{"jdbc:postgresql://remote.example.org:5432/mkoperation_production",
                "jdbc:postgresql://127.0.0.1:5432/mkoperation_instagram_lab","jdbc:postgresql://127.0.0.1:5432/mkoperation_demo",
                "jdbc:postgresql://127.0.0.1:5432/mkoperation_test","jdbc:postgresql://user:secret@127.0.0.1:5432/mkoperation",
                "jdbc:postgresql://127.0.0.1:5432/mkoperation?password=synthetic","jdbc:postgresql://127.0.0.1:0/mkoperation"}){
            rejected(configured().withProperty("spring.datasource.url",url));
        }
    }
    @Test void rejectsAdministrativeAndLabRolesAndMissingPasswords(){
        for(String user:new String[]{"postgres","POSTGRES","codex_lab","codex_demo","codex_test",""}){
            rejected(configured().withProperty("spring.datasource.username",user));
        }
        for(String password:new String[]{"","short","${MISSING_PASSWORD}"}){
            rejected(configured().withProperty("spring.datasource.password",password));
        }
    }
    @Test void rejectsAmbiguousOrLocalHttpsOrigins(){
        for(String origin:new String[]{"http://mkoperation.example.org","https://localhost","https://127.0.0.1",
                "https://server.LOCAL","https://server.invalid","https://mkoperation.example.org/path",
                "https://mkoperation.example.org?secret=synthetic","https://user:secret@mkoperation.example.org",
                "https://mkoperation.example.org#fragment","https://mkoperation.example.org:444"}){
            rejected(configured().withProperty("mkoperation.server.public-origin",origin));
        }
    }
    @Test void rejectsExternalBindingWeakCookiesAndBroadProxyTrust(){
        for(var entry:Map.of("server.address","0.0.0.0","server.servlet.session.cookie.secure","false",
                "server.servlet.session.cookie.http-only","false","server.servlet.session.cookie.same-site","none",
                "server.servlet.session.cookie.name","MKOP_LAB_SESSION","server.forward-headers-strategy","none",
                "server.tomcat.remoteip.internal-proxies",".*").entrySet()){
            rejected(configured().withProperty(entry.getKey(),entry.getValue()));
        }
        for(String port:new String[]{"8088","8089","8090","80","65536","invalid"}){
            rejected(configured().withProperty("server.port",port));
        }
    }
    @Test void neverEnablesDestructiveSchemaChangesOrAdditionalExternalEffects(){
        rejected(configured().withProperty("spring.jpa.hibernate.ddl-auto","update"));
        rejected(configured().withProperty("spring.flyway.clean-disabled","false"));
        for(String flag:new String[]{"mkoperation.meta.enabled","mkoperation.real-publishing.enabled",
                "mkoperation.real-publishing.stories-enabled","mkoperation.real-publishing.carousels-enabled",
                "mkoperation.real-publishing.scheduling-enabled","mkoperation.real-publishing.reels-enabled",
                "mkoperation.simulation.enabled","mkoperation.scheduler.enabled"}){
            rejected(configured().withProperty(flag,"true"));
        }
    }
    @Test void rejectsMissingMalformedAndWrongSizeMfaKeys(){
        for(String key:new String[]{"","not-base64","${MISSING_MFA_KEY}",
                Base64.getEncoder().encodeToString(new byte[31]),Base64.getEncoder().encodeToString(new byte[33])}){
            rejected(configured().withProperty("mkoperation.security.mfa-key",key));
        }
    }
    @Test void refusesDisabledOrInvalidReauthentication(){
        for(String value:new String[]{"false","not-a-boolean"}){
            rejected(configured().withProperty("mkoperation.security.reauthentication-required",value));
        }
    }
    @Test void missingMfaKeyStopsBeforeDatasourceInitialization(){
        Probe.created.set(false);
        try(var context=new AnnotationConfigApplicationContext()){
            context.getEnvironment().merge(configured().withProperty("mkoperation.security.mfa-key",""));
            context.register(WindowsServerConfiguration.class,Probe.class);
            assertThrows(RuntimeException.class,context::refresh);
            assertFalse(Probe.created.get());
        }
    }
    @Test void initialProvisioningRequiresTheNormalStrongPassword(){
        rejected(configured().withProperty("mkoperation.bootstrap.enabled","true").withProperty("MKOP_BOOTSTRAP_PASSWORD","short"));
        assertDoesNotThrow(()->WindowsServerConfiguration.validate(configured().withProperty("mkoperation.bootstrap.enabled","true")
                .withProperty("MKOP_BOOTSTRAP_PASSWORD","synthetic-strong-bootstrap-password")));
    }
    @Test void invalidConfigurationStopsBeforeAnyDatasourceBeanCanInitialize(){
        Probe.created.set(false);
        try(var context=new AnnotationConfigApplicationContext()){
            context.getEnvironment().setActiveProfiles("windows-server");
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("unsafe",Map.of("server.address","0.0.0.0")));
            context.register(WindowsServerConfiguration.class,Probe.class);
            assertThrows(RuntimeException.class,context::refresh);
            assertFalse(Probe.created.get());
        }
    }
    @Configuration static class Probe {
        static final AtomicBoolean created=new AtomicBoolean();
        @Bean Object datasourceProbe(){created.set(true);return new Object();}
    }
    private static MockEnvironment configured(){
        var env=new MockEnvironment().withProperty("server.address","127.0.0.1").withProperty("server.port","8080")
                .withProperty("spring.datasource.url","jdbc:postgresql://127.0.0.1:5432/mkoperation_production")
                .withProperty("spring.datasource.username","mkoperation_app").withProperty("spring.datasource.password","synthetic-database-password-only")
                .withProperty("mkoperation.server.public-origin","https://mkoperation.example.org")
                .withProperty("server.servlet.session.cookie.name","MKOP_SERVER_SESSION").withProperty("server.servlet.session.cookie.secure","true")
                .withProperty("server.servlet.session.cookie.http-only","true").withProperty("server.servlet.session.cookie.same-site","lax")
                .withProperty("server.forward-headers-strategy","native").withProperty("server.tomcat.remoteip.internal-proxies","127\\.0\\.0\\.1")
                .withProperty("spring.jpa.hibernate.ddl-auto","validate").withProperty("spring.flyway.clean-disabled","true")
                .withProperty("mkoperation.security.mfa-key",Base64.getEncoder().encodeToString(new byte[32]))
                .withProperty("mkoperation.security.reauthentication-required","true");
        env.setActiveProfiles("windows-server");return env;
    }
    private static void rejected(MockEnvironment env){
        var error=assertThrows(IllegalStateException.class,()->WindowsServerConfiguration.validate(env));
        assertNull(error.getCause());assertFalse(error.getMessage().contains("synthetic"));
    }
}
