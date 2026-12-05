package com.mkservice.mkoperation.integration.meta;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Server-side configuration only: never serialize this object or its secrets. */
@Component
public final class MetaSettings {
    private static final Set<String> SCOPES = Set.of("instagram_business_basic", "instagram_business_content_publish");
    private final boolean enabled;
    private final String appId;
    private final String appSecret;
    private final URI redirectUri;
    private final String graphVersion;
    private final byte[] tokenKey;

    public MetaSettings(Environment environment) {
        enabled = environment.getProperty("mkoperation.meta.enabled", Boolean.class, false);
        if (!enabled) {
            appId = "";
            appSecret = "";
            redirectUri = null;
            graphVersion = "";
            tokenKey = null;
            return;
        }
        appId = required(environment, "instagram-app-id");
        appSecret = required(environment, "instagram-app-secret");
        graphVersion = required(environment, "graph-version");
        if (!appId.matches("[0-9]{1,100}") || !graphVersion.matches("v[0-9]+\\.[0-9]+")) {
            throw invalidConfiguration();
        }
        try {
            redirectUri = URI.create(required(environment, "redirect-uri"));
            tokenKey = Base64.getDecoder().decode(required(environment, "token-key"));
        } catch (IllegalArgumentException exception) {
            throw invalidConfiguration();
        }
        if (!"https".equals(redirectUri.getScheme()) || redirectUri.getHost() == null
                || redirectUri.getRawUserInfo() != null || redirectUri.getRawQuery() != null
                || redirectUri.getRawFragment() != null
                || !"/api/meta/instagram/callback".equals(redirectUri.getRawPath())
                || tokenKey.length != 32 || appSecret.length() > 1024
                || appSecret.codePoints().anyMatch(Character::isWhitespace)) {
            throw invalidConfiguration();
        }
    }

    public boolean enabled() { return enabled; }
    public String appId() { requireEnabled(); return appId; }
    public String appSecret() { requireEnabled(); return appSecret; }
    public URI redirectUri() { requireEnabled(); return redirectUri; }
    public String graphVersion() { requireEnabled(); return graphVersion; }
    public byte[] tokenKey() { requireEnabled(); return tokenKey.clone(); }
    public static Set<String> requiredScopes() { return SCOPES; }

    public URI authorizationUri(String state) {
        requireEnabled();
        if (state == null || !state.matches("[A-Za-z0-9_-]{43,128}")) {
            throw new IllegalArgumentException("Estado de autorização inválido.");
        }
        return URI.create("https://www.instagram.com/oauth/authorize?client_id=" + encode(appId)
                + "&redirect_uri=" + encode(redirectUri.toString()) + "&response_type=code&scope="
                + encode("instagram_business_basic,instagram_business_content_publish") + "&state=" + encode(state));
    }

    private void requireEnabled() {
        if (!enabled) { throw new IllegalStateException("A integração com a Meta está desabilitada."); }
    }

    private static String required(Environment environment, String field) {
        String value = environment.getProperty("mkoperation.meta." + field);
        if (value == null || value.isBlank() || value.contains("${")) { throw invalidConfiguration(); }
        return value.strip();
    }

    private static IllegalStateException invalidConfiguration() {
        return new IllegalStateException("Configuração Meta inválida. Confira os campos obrigatórios no ambiente do servidor.");
    }

    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
}
