package com.mkservice.mkoperation.bootstrap;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import static org.junit.jupiter.api.Assertions.*;

class LinuxInstagramCredentialImportTest {
    @TempDir Path credentials;

    @Test void importsAllPrivateMetaFilesBeforeAnyDatasourceCanInitialize() throws Exception {
        writeCredentials();
        Probe.created.set(false);
        try (var context = application().run()) {
            assertTrue(Probe.created.get());
            assertTrue(context.getEnvironment().containsProperty("MKOP_META_TOKEN_KEY"));
            assertEquals("linux-instagram-test", context.getEnvironment().getActiveProfiles()[0]);
        }
    }

    @Test void missingAppSecretRefusesStartupBeforeTheDatasource() throws Exception {
        writeCredentials();
        Files.delete(credentials.resolve("MKOP_META_INSTAGRAM_APP_SECRET"));
        Probe.created.set(false);
        assertThrows(RuntimeException.class, () -> application().run());
        assertFalse(Probe.created.get());
    }

    private void writeCredentials() throws Exception {
        Files.writeString(credentials.resolve("MKOP_DB_PASSWORD"), "synthetic-database-password");
        Files.writeString(credentials.resolve("MKOP_MFA_ENCRYPTION_KEY"), Base64.getEncoder().encodeToString(new byte[32]));
        Files.writeString(credentials.resolve("MKOP_META_INSTAGRAM_APP_ID"), "123456789");
        Files.writeString(credentials.resolve("MKOP_META_INSTAGRAM_APP_SECRET"), "synthetic-app-secret");
        Files.writeString(credentials.resolve("MKOP_META_GRAPH_VERSION"), "v99.0");
        Files.writeString(credentials.resolve("MKOP_META_TOKEN_KEY"), Base64.getEncoder().encodeToString(new byte[32]));
    }

    private SpringApplication application() {
        var app = new SpringApplication(LinuxInstagramTestConfiguration.class, Probe.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setAdditionalProfiles("linux-instagram-test");
        app.setBannerMode(Banner.Mode.OFF);
        app.setLogStartupInfo(false);
        var properties = new HashMap<String, Object>();
        properties.put("spring.config.location", "classpath:/application-linux-instagram-test.properties");
        properties.put("spring.config.import", "configtree:" + credentials.toAbsolutePath().toString().replace('\\', '/') + "/");
        properties.put("MKOP_DB_URL", "jdbc:postgresql://127.0.0.1:5432/mkoperation_staging");
        properties.put("MKOP_DB_USERNAME", "unifef_preview");
        properties.put("MKOP_PUBLIC_ORIGIN", "https://vps.example.org");
        properties.put("MKOP_META_ENABLED", "true");
        properties.put("MKOP_META_REDIRECT_URI", "https://vps.example.org/api/meta/instagram/callback");
        properties.put("MKOP_REAL_PUBLISHING_ENABLED", "true");
        properties.put("MKOP_REAL_PUBLIC_BASE_URI", "https://vps.example.org");
        app.setDefaultProperties(properties);
        return app;
    }

    @Configuration static class Probe {
        static final AtomicBoolean created = new AtomicBoolean();
        @Bean Object datasourceProbe() { created.set(true); return new Object(); }
    }
}
