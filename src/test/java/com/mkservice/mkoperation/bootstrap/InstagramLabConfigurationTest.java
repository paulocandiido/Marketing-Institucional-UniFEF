package com.mkservice.mkoperation.bootstrap;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class InstagramLabConfigurationTest {
    @Test void acceptsOnlyTheIsolatedLoopbackDatabaseWithoutOpeningIt() {
        assertDoesNotThrow(() -> InstagramLabConfiguration.validate(local()));
    }

    @Test void rejectsRealDatabaseRemoteBindingParametersAndWrongUser() {
        for (String url : new String[]{
                "jdbc:postgresql://127.0.0.1:5432/mkoperation",
                "jdbc:postgresql://127.0.0.1:5432/mkoperation_instagram_lab",
                "jdbc:postgresql://localhost:55441/mkoperation_instagram_lab",
                "jdbc:postgresql://example.invalid:55441/mkoperation_instagram_lab",
                "jdbc:postgresql://127.0.0.1:55441/mkoperation_instagram_lab?currentSchema=public"}) {
            assertThrows(IllegalStateException.class, () -> InstagramLabConfiguration.validate(local().withProperty("spring.datasource.url", url)));
        }
        assertThrows(IllegalStateException.class, () -> InstagramLabConfiguration.validate(local().withProperty("server.address", "0.0.0.0")));
        assertThrows(IllegalStateException.class, () -> InstagramLabConfiguration.validate(local().withProperty("spring.datasource.username", "postgres")));
        assertThrows(IllegalStateException.class, () -> InstagramLabConfiguration.validate(local().withProperty("server.port", "8088")));
        assertThrows(IllegalStateException.class, () -> InstagramLabConfiguration.validate(local().withProperty("server.servlet.session.cookie.name", "JSESSIONID")));
    }

    @Test void rejectsTheWeakDemoProfileAndUnconfiguredForwarding() {
        var mixed = local(); mixed.setActiveProfiles("instagram-lab", "local-demo");
        assertThrows(IllegalStateException.class, () -> InstagramLabConfiguration.validate(mixed));
        assertThrows(IllegalStateException.class, () -> InstagramLabConfiguration.validate(local().withProperty("server.forward-headers-strategy", "native")));
        assertThrows(IllegalStateException.class, () -> InstagramLabConfiguration.validate(local().withProperty("mkoperation.real-publishing.enabled", "true")));
        assertThrows(IllegalStateException.class, () -> InstagramLabConfiguration.validate(local().withProperty("mkoperation.simulation.enabled", "true")));
    }

    @Test void requiresSecureCookiesAndOnlyLoopbackAsTrustedProxyForMeta() {
        var enabled = local().withProperty("mkoperation.meta.enabled", "true")
                .withProperty("mkoperation.real-publishing.enabled", "true")
                .withProperty("server.servlet.session.cookie.secure", "true")
                .withProperty("server.forward-headers-strategy", "native")
                .withProperty("server.tomcat.remoteip.internal-proxies", "127\\.0\\.0\\.1");
        assertDoesNotThrow(() -> InstagramLabConfiguration.validate(enabled));
        assertThrows(IllegalStateException.class, () -> InstagramLabConfiguration.validate(enabled.withProperty("server.tomcat.remoteip.internal-proxies", ".*")));
        enabled.withProperty("server.tomcat.remoteip.internal-proxies", "127\\.0\\.0\\.1")
                .withProperty("server.servlet.session.cookie.secure", "false");
        assertThrows(IllegalStateException.class, () -> InstagramLabConfiguration.validate(enabled));
    }

    @Test void initialAccessAlwaysUsesTheNormalStrongPasswordPolicy() {
        var initial = local().withProperty("mkoperation.bootstrap.enabled", "true").withProperty("MKOP_BOOTSTRAP_PASSWORD", "short");
        assertThrows(IllegalStateException.class, () -> InstagramLabConfiguration.validate(initial));
        initial.withProperty("MKOP_BOOTSTRAP_PASSWORD", "synthetic-lab-bootstrap-password");
        assertDoesNotThrow(() -> InstagramLabConfiguration.validate(initial));
    }

    private static MockEnvironment local() {
        return new MockEnvironment().withProperty("spring.datasource.url", "jdbc:postgresql://127.0.0.1:55441/mkoperation_instagram_lab")
                .withProperty("spring.datasource.username", "codex_lab").withProperty("spring.datasource.password", "")
                .withProperty("server.servlet.session.cookie.name", "MKOP_LAB_SESSION")
                .withProperty("server.address", "127.0.0.1").withProperty("server.forward-headers-strategy", "none");
    }
}
