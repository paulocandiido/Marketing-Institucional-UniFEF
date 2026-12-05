package com.mkservice.mkoperation.bootstrap;

import com.mkservice.mkoperation.integration.meta.InstagramTestScope;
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

class LinuxInstagramTestConfigurationTest {
    @Test void acceptsActualPropertiesWithBothExplicitOptInsAndOnlyApprovedProfiles() throws IOException {
        assertDoesNotThrow(() -> LinuxInstagramTestConfiguration.validate(configured()));
    }

    @Test void requiresMetaAndRealPublishingOptIns() throws IOException {
        for (String flag : new String[]{"MKOP_META_ENABLED", "MKOP_REAL_PUBLISHING_ENABLED"}) {
            rejected(configured().withProperty(flag, "false"));
        }
    }

    @Test void rejectsMixedOrWrongActiveProfiles() throws IOException {
        for (String profile : new String[]{"local-demo", "instagram-lab", "linux-preview", "windows-server", "test", "custom"}) {
            var env = configured();
            env.setActiveProfiles(InstagramTestScope.PROFILE, profile);
            rejected(env);
            env.setActiveProfiles(profile);
            rejected(env);
        }
    }

    @Test void refusesThirdNamesMissingNamesAndAmbiguousLists() throws IOException {
        for (String value : new String[]{"", "curso.sistemas", "instituicaofef", "curso.sistemas,instituicaofef,other.course",
                "curso.sistemas,other.course", "curso.sistemas,instituicaofef,", "curso.sistemas,curso.sistemas",
                "curso.sistemas,instituicaofef,curso.sistemas", "@curso.sistemas,instituicaofef"}) {
            rejected(configured().withProperty("MKOP_REAL_ALLOWED_USERNAMES", value));
        }
        assertDoesNotThrow(() -> LinuxInstagramTestConfiguration.validate(configured()
                .withProperty("MKOP_REAL_ALLOWED_USERNAMES", " InstituicaoFEF , Curso.Sistemas ")));
    }

    @Test void requiresFixedLoopbackPortsAndTheAuthenticatedStagingDatabase() throws IOException {
        for (String database : new String[]{"mkoperation", "mkoperation_production", "mkoperation_demo", "mkoperation_instagram_lab"}) {
            rejected(configured().withProperty("MKOP_DB_URL", "jdbc:postgresql://127.0.0.1:5432/" + database));
        }
        for (String url : new String[]{"jdbc:postgresql://127.0.0.1:5433/mkoperation_staging",
                "jdbc:postgresql://remote.example.org:5432/mkoperation_staging",
                "jdbc:postgresql://127.0.0.1:5432/mkoperation_staging?password=synthetic"}) {
            rejected(configured().withProperty("MKOP_DB_URL", url));
        }
        for (String port : new String[]{"80", "8088", "8091", "not-a-port"}) {
            rejected(configured().withProperty("server.port", port));
        }
        for (String username : new String[]{"postgres", "codex_lab", "codex_test", ""}) {
            rejected(configured().withProperty("MKOP_DB_USERNAME", username));
        }
        rejected(configured().withProperty("MKOP_DB_PASSWORD", "short"));
    }

    @Test void preservesCommonSessionProxyMfaAndSchemaProtections() throws IOException {
        for (var entry : Map.of("server.address", "0.0.0.0", "server.servlet.session.cookie.secure", "false",
                "server.servlet.session.cookie.http-only", "false", "server.servlet.session.cookie.same-site", "none",
                "server.servlet.session.cookie.name", "MKOP_PREVIEW_SESSION", "server.tomcat.remoteip.internal-proxies", ".*",
                "server.forward-headers-strategy", "none", "spring.jpa.hibernate.ddl-auto", "update",
                "spring.flyway.clean-disabled", "false", "mkoperation.security.reauthentication-required", "false").entrySet()) {
            rejected(configured().withProperty(entry.getKey(), entry.getValue()));
        }
        for (String key : new String[]{"", "not-base64", Base64.getEncoder().encodeToString(new byte[31])}) {
            rejected(configured().withProperty("MKOP_MFA_ENCRYPTION_KEY", key));
        }
    }

    @Test void neverReprovisionsExistingServerOrStartsFakeWorkers() throws IOException {
        rejected(configured().withProperty("MKOP_BOOTSTRAP_ENABLED", "true"));
        rejected(configured().withProperty("mkoperation.simulation.enabled", "true"));
        rejected(configured().withProperty("mkoperation.scheduler.enabled", "true"));
    }

    @Test void requiresPublicHttpsOriginAndExactlyTheSameMediaOrigin() throws IOException {
        for (String origin : new String[]{"http://vps.example.org", "https://localhost", "https://127.0.0.1",
                "https://vps.invalid", "https://vps.example.org/path", "https://vps.example.org:444"}) {
            rejected(configured().withProperty("MKOP_PUBLIC_ORIGIN", origin));
        }
        for (String base : new String[]{"http://vps.example.org", "https://other.example.org", "https://vps.example.org/path",
                "https://vps.example.org:444", "https://user:synthetic@vps.example.org", "https://vps.example.org?synthetic=1",
                "https://vps.example.org#fragment", ""}) {
            rejected(configured().withProperty("MKOP_REAL_PUBLIC_BASE_URI", base));
        }
        assertDoesNotThrow(() -> LinuxInstagramTestConfiguration.validate(configured()
                .withProperty("MKOP_REAL_PUBLIC_BASE_URI", "https://VPS.example.org:443/")));
    }

    @Test void requiresExactCallbackOnTheSameOrigin() throws IOException {
        for (String redirect : new String[]{"https://other.example.org/api/meta/instagram/callback",
                "https://vps.example.org:444/api/meta/instagram/callback", "https://vps.example.org/other/callback",
                "http://vps.example.org/api/meta/instagram/callback", "https://vps.example.org/api/meta/instagram/callback?x=1"}) {
            rejected(configured().withProperty("MKOP_META_REDIRECT_URI", redirect));
        }
    }

    @Test void malformedOrIncompleteMetaConfigurationIsRejectedOffline() throws IOException {
        for (var entry : Map.of("MKOP_META_INSTAGRAM_APP_ID", "not-an-id", "MKOP_META_INSTAGRAM_APP_SECRET", "",
                "MKOP_META_GRAPH_VERSION", "latest", "MKOP_META_TOKEN_KEY", "not-base64").entrySet()) {
            rejected(configured().withProperty(entry.getKey(), entry.getValue()));
        }
        rejected(configured().withProperty("MKOP_META_TOKEN_KEY", Base64.getEncoder().encodeToString(new byte[31])));
    }

    @Test void optionalFormatsAreIndependentAndDisabledByDefault() throws IOException {
        for (String capability : new String[]{"STORIES", "CAROUSELS", "SCHEDULING", "REELS"}) {
            String property = "mkoperation.real-publishing." + capability.toLowerCase(java.util.Locale.ROOT) + "-enabled";
            var env = configured();
            assertFalse(env.getProperty(property, Boolean.class));
            env.withProperty("MKOP_REAL_" + capability + "_ENABLED", "true");
            assertTrue(env.getProperty(property, Boolean.class));
            assertDoesNotThrow(() -> LinuxInstagramTestConfiguration.validate(env));
            rejected(configured().withProperty("MKOP_REAL_" + capability + "_ENABLED", "invalid-boolean"));
        }
    }

    @Test void invalidMetaStopsBeforeAnyApplicationBeanCanInitialize() throws IOException {
        Probe.created.set(false);
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().merge(configured().withProperty("MKOP_META_TOKEN_KEY", "invalid-key"));
            context.register(LinuxInstagramTestConfiguration.class, Probe.class);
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
                .withProperty("MKOP_DB_URL", "jdbc:postgresql://127.0.0.1:5432/mkoperation_staging")
                .withProperty("MKOP_DB_USERNAME", "unifef_preview")
                .withProperty("MKOP_DB_PASSWORD", "synthetic-database-password")
                .withProperty("MKOP_PUBLIC_ORIGIN", "https://vps.example.org")
                .withProperty("MKOP_MFA_ENCRYPTION_KEY", Base64.getEncoder().encodeToString(new byte[32]))
                .withProperty("MKOP_META_ENABLED", "true")
                .withProperty("MKOP_REAL_PUBLISHING_ENABLED", "true")
                .withProperty("MKOP_REAL_PUBLIC_BASE_URI", "https://vps.example.org")
                .withProperty("MKOP_META_INSTAGRAM_APP_ID", "123456789")
                .withProperty("MKOP_META_INSTAGRAM_APP_SECRET", "synthetic-app-secret")
                .withProperty("MKOP_META_REDIRECT_URI", "https://vps.example.org/api/meta/instagram/callback")
                .withProperty("MKOP_META_GRAPH_VERSION", "v24.0")
                .withProperty("MKOP_META_TOKEN_KEY", Base64.getEncoder().encodeToString(new byte[32]));
        env.getPropertySources().addLast(new ResourcePropertySource("classpath:application-linux-instagram-test.properties"));
        env.setActiveProfiles(InstagramTestScope.PROFILE);
        return env;
    }

    private static void rejected(MockEnvironment env) {
        var exception = assertThrows(IllegalStateException.class, () -> LinuxInstagramTestConfiguration.validate(env));
        assertNull(exception.getCause());
        assertFalse(exception.getMessage().contains("synthetic"));
    }
}
