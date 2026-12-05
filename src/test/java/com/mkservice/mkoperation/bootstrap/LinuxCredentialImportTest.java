package com.mkservice.mkoperation.bootstrap;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import static org.junit.jupiter.api.Assertions.*;

/** Exercise Boot's real configtree import, as used by systemd LoadCredential, without a database. */
class LinuxCredentialImportTest {
    @TempDir Path credentials;

    @Test void importsCredentialFilesAndRunsTheGateBeforeApplicationBeans() throws Exception {
        Files.writeString(credentials.resolve("MKOP_DB_PASSWORD"), "synthetic-database-password");
        Files.writeString(credentials.resolve("MKOP_MFA_ENCRYPTION_KEY"), Base64.getEncoder().encodeToString(new byte[32]));
        Probe.created.set(false);
        try (var context = application().run()) {
            assertTrue(Probe.created.get());
            assertTrue(context.getEnvironment().containsProperty("MKOP_DB_PASSWORD"));
            assertEquals("linux-preview", context.getEnvironment().getActiveProfiles()[0]);
        }
    }

    @Test void missingCredentialRefusesStartupBeforeAnyDatasourceBean() throws Exception {
        Files.writeString(credentials.resolve("MKOP_DB_PASSWORD"), "synthetic-database-password");
        Probe.created.set(false);
        assertThrows(RuntimeException.class, () -> application().run());
        assertFalse(Probe.created.get());
    }

    private SpringApplication application() {
        var application = new SpringApplication(LinuxPreviewConfiguration.class, Probe.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setAdditionalProfiles("linux-preview");
        application.setBannerMode(Banner.Mode.OFF);
        application.setLogStartupInfo(false);
        application.setDefaultProperties(Map.of(
                "spring.config.location", "classpath:/application-linux-preview.properties",
                "spring.config.import", "configtree:" + credentials.toAbsolutePath().toString().replace('\\', '/') + "/",
                "spring.datasource.url", "jdbc:postgresql://127.0.0.1:5432/mkoperation_staging",
                "spring.datasource.username", "unifef_preview",
                "spring.datasource.password", "${MKOP_DB_PASSWORD}",
                "mkoperation.security.mfa-key", "${MKOP_MFA_ENCRYPTION_KEY}",
                "MKOP_PUBLIC_ORIGIN", "https://vps.example.org"));
        return application;
    }

    @Configuration static class Probe {
        static final AtomicBoolean created = new AtomicBoolean();
        @Bean Object datasourceProbe() { created.set(true); return new Object(); }
    }
}
