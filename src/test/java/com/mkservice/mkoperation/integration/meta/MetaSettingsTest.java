package com.mkservice.mkoperation.integration.meta;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class MetaSettingsTest {
    static MockEnvironment configuredEnvironment() {
        return new MockEnvironment()
                .withProperty("mkoperation.meta.enabled", "true")
                .withProperty("mkoperation.meta.instagram-app-id", "123456789")
                .withProperty("mkoperation.meta.instagram-app-secret", "synthetic-test-app-secret")
                .withProperty("mkoperation.meta.redirect-uri", "https://mkoperation.example/api/meta/instagram/callback")
                .withProperty("mkoperation.meta.graph-version", "v25.0")
                .withProperty("mkoperation.meta.token-key", Base64.getEncoder().encodeToString(new byte[32]));
    }

    @Test
    void disabledIntegrationNeedsNoSecretsAndDoesNotExposeThem() {
        MetaSettings settings = new MetaSettings(new MockEnvironment());
        assertFalse(settings.enabled());
        assertThrows(IllegalStateException.class, settings::tokenKey);
        assertThrows(IllegalStateException.class, settings::appSecret);
        assertThrows(IllegalStateException.class, () -> settings.authorizationUri("x".repeat(43)));
    }

    @Test
    void enabledIntegrationRejectsMissingOrMalformedConfigurationWithoutEchoingValues() {
        assertThrows(IllegalStateException.class,
                () -> new MetaSettings(new MockEnvironment().withProperty("mkoperation.meta.enabled", "true")));
        for (String uri : new String[]{"http://localhost/api/meta/instagram/callback", "https://mkoperation.example/callback",
                "https://mkoperation.example/api/meta/instagram/callback?secret=do-not-echo",
                "https://person:do-not-echo@mkoperation.example/api/meta/instagram/callback",
                "https://mkoperation.example/api/meta/instagram/callback#fragment"}) {
            var exception = assertThrows(IllegalStateException.class, () -> new MetaSettings(configuredEnvironment()
                    .withProperty("mkoperation.meta.redirect-uri", uri)));
            assertFalse(exception.toString().contains("do-not-echo"));
            assertNull(exception.getCause());
        }
        assertThrows(IllegalStateException.class, () -> new MetaSettings(configuredEnvironment()
                .withProperty("mkoperation.meta.graph-version", "v25.0/../../evil")));
        assertThrows(IllegalStateException.class, () -> new MetaSettings(configuredEnvironment()
                .withProperty("mkoperation.meta.token-key", "not-base64")));
        assertThrows(IllegalStateException.class, () -> new MetaSettings(configuredEnvironment()
                .withProperty("mkoperation.meta.token-key", Base64.getEncoder().encodeToString(new byte[16]))));
    }

    @Test
    void authorizationIsPinnedToOfficialInstagramAndOnlyNeededScopes() {
        MetaSettings settings = new MetaSettings(configuredEnvironment());
        String state = "s".repeat(43);
        var uri = settings.authorizationUri(state);
        assertEquals("https", uri.getScheme());
        assertEquals("www.instagram.com", uri.getHost());
        assertEquals("/oauth/authorize", uri.getPath());
        String query = URLDecoder.decode(uri.getRawQuery(), StandardCharsets.UTF_8);
        assertTrue(query.contains("response_type=code"));
        assertTrue(query.contains("state=" + state));
        assertTrue(query.contains("redirect_uri=" + settings.redirectUri()));
        assertTrue(query.contains("scope=instagram_business_basic,instagram_business_content_publish"));
        assertFalse(query.contains("synthetic-test-app-secret"));
        assertFalse(query.contains("manage_messages"));
        assertThrows(IllegalArgumentException.class, () -> settings.authorizationUri("predictable"));
        byte[] copy = settings.tokenKey();
        copy[0] = 99;
        assertNotEquals(99, settings.tokenKey()[0]);
    }
}
