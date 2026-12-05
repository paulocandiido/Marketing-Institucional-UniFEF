package com.mkservice.mkoperation.bootstrap;

import java.io.IOException;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class LinuxPreviewConfigurationTest {
    @Test void acceptsTheActualProfileWithPrivateDatabaseAndStrongCredentials() throws IOException {
        assertDoesNotThrow(() -> LinuxPreviewConfiguration.validate(configured()));
    }

    @Test void refusesEveryRealPublishingEffectEvenWhenOverridden() throws IOException {
        for (String flag : new String[]{"mkoperation.meta.enabled", "mkoperation.real-publishing.enabled",
                "mkoperation.real-publishing.stories-enabled", "mkoperation.real-publishing.carousels-enabled",
                "mkoperation.real-publishing.scheduling-enabled", "mkoperation.real-publishing.reels-enabled"}) {
            rejected(configured().withProperty(flag, "true"));
        }
    }

    @Test void rejectsMixedProfilesAndDatabasesOutsideThePresentation() throws IOException {
        for (String profile : new String[]{"local-demo", "instagram-lab", "windows-server", "custom"}) {
            var env = configured();
            env.setActiveProfiles("linux-preview", profile);
            rejected(env);
        }
        for (String database : new String[]{"mkoperation", "mkoperation_production", "mkoperation_demo", "mkoperation_instagram_lab"}) {
            rejected(configured().withProperty("spring.datasource.url", "jdbc:postgresql://127.0.0.1:5432/" + database));
        }
    }

    @Test void validatesCookiesProxyMfaAndPermissionsBeforeStarting() throws IOException {
        for (var entry : Map.of("server.address", "0.0.0.0", "server.servlet.session.cookie.secure", "false",
                "server.tomcat.remoteip.internal-proxies", ".*", "spring.jpa.hibernate.ddl-auto", "create",
                "mkoperation.security.reauthentication-required", "false", "spring.datasource.username", "postgres",
                "mkoperation.server.public-origin", "http://vps.example.org",
                "mkoperation.security.mfa-key", "invalid").entrySet()) {
            rejected(configured().withProperty(entry.getKey(), entry.getValue()));
        }
    }

    @Test void rejectsWeakInitialPasswordsWithoutLeakingTheValue() throws IOException {
        var env = configured().withProperty("mkoperation.bootstrap.enabled", "true").withProperty("MKOP_BOOTSTRAP_PASSWORD", "short");
        var exception = assertThrows(IllegalStateException.class, () -> LinuxPreviewConfiguration.validate(env));
        assertFalse(exception.getMessage().contains("short"));
    }

    @Test void requiresExplicitSimulationAndSchedulerForThePresentation() throws IOException {
        for (String flag : new String[]{"mkoperation.simulation.enabled", "mkoperation.scheduler.enabled"}) {
            rejected(configured().withProperty(flag, "false"));
        }
    }

    @Test void unsafeConfigurationStopsBeforeTheDatasource() throws IOException {
        Probe.created.set(false);
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().merge(configured().withProperty("mkoperation.meta.enabled", "true"));
            context.register(LinuxPreviewConfiguration.class, Probe.class);
            assertThrows(RuntimeException.class, context::refresh);
            assertFalse(Probe.created.get());
        }
    }

    @Configuration static class Probe {
        static final AtomicBoolean created = new AtomicBoolean();
        @Bean Object datasourceProbe() { created.set(true); return new Object(); }
    }

    private static MockEnvironment configured() throws IOException {
        var env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://127.0.0.1:5432/mkoperation_staging")
                .withProperty("spring.datasource.username", "unifef_preview")
                .withProperty("spring.datasource.password", "synthetic-database-password")
                .withProperty("MKOP_PUBLIC_ORIGIN", "https://vps.example.org")
                .withProperty("mkoperation.security.mfa-key", Base64.getEncoder().encodeToString(new byte[32]));
        env.getPropertySources().addLast(new ResourcePropertySource("classpath:application-linux-preview.properties"));
        env.setActiveProfiles("linux-preview");
        return env;
    }

    private static void rejected(MockEnvironment env) {
        assertThrows(IllegalStateException.class, () -> LinuxPreviewConfiguration.validate(env));
    }
}
