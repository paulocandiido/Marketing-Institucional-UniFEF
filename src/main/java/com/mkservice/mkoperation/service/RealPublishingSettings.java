package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.integration.meta.MetaSettings;
import com.mkservice.mkoperation.integration.meta.InstagramTestScope;
import java.net.URI;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/** Explicit laboratory gate; never upgrades the demonstration or its queued simulations. */
@Component
public final class RealPublishingSettings {
    private final boolean enabled;
    private final boolean connectionScopeRestricted;
    private final Set<String> allowed;
    private final URI publicBase;
    private final boolean stories;
    private final boolean carousels;
    private final boolean scheduling;
    private final boolean reels;
    public RealPublishingSettings(Environment environment, MetaSettings meta) {
        connectionScopeRestricted = environment.acceptsProfiles(Profiles.of(InstagramTestScope.PROFILE));
        enabled = environment.getProperty("mkoperation.real-publishing.enabled", Boolean.class, false);
        // New external effects require a separate, explicit opt-in after validation.
        stories=enabled&&environment.getProperty("mkoperation.real-publishing.stories-enabled",Boolean.class,false);
        carousels=enabled&&environment.getProperty("mkoperation.real-publishing.carousels-enabled",Boolean.class,false);
        scheduling=enabled&&environment.getProperty("mkoperation.real-publishing.scheduling-enabled",Boolean.class,false);
        reels=enabled&&environment.getProperty("mkoperation.real-publishing.reels-enabled",Boolean.class,false);
        if (enabled || connectionScopeRestricted) {
            String list = environment.getProperty("mkoperation.real-publishing.allowed-usernames", "");
            allowed = Arrays.stream(list.split(",")).map(String::strip).map(s -> s.toLowerCase(Locale.ROOT))
                    .collect(Collectors.toUnmodifiableSet());
            if (allowed.isEmpty() || allowed.stream().anyMatch(s -> !s.matches("[a-z0-9._]{1,30}"))
                    || connectionScopeRestricted && !allowed.equals(InstagramTestScope.USERNAMES)) { throw invalid(); }
        } else { allowed = Set.of(); }
        if (!enabled) { publicBase = null; return; }
        if (!meta.enabled() || environment.acceptsProfiles(Profiles.of("local-demo"))
                || !environment.acceptsProfiles(Profiles.of("instagram-lab", "test", InstagramTestScope.PROFILE))) { throw invalid(); }
        try { publicBase = URI.create(environment.getRequiredProperty("mkoperation.real-publishing.public-base-uri")); }
        catch (IllegalArgumentException exception) { throw invalid(); }
        if (!"https".equals(publicBase.getScheme()) || publicBase.getHost() == null
                || publicBase.getRawUserInfo() != null || publicBase.getRawQuery() != null || publicBase.getRawFragment() != null
                || !(publicBase.getPath().isEmpty() || publicBase.getPath().equals("/"))
                || publicBase.getHost().equalsIgnoreCase("localhost") || publicBase.getHost().equals("127.0.0.1")
                || publicBase.getHost().equals("[::1]") || !publicBase.getHost().equalsIgnoreCase(meta.redirectUri().getHost())
                || port(publicBase) != port(meta.redirectUri())) { throw invalid(); }
    }
    public boolean enabled() { return enabled; }
    public boolean connectionScopeRestricted() { return connectionScopeRestricted; }
    public boolean storiesEnabled(){return stories;}
    public boolean carouselsEnabled(){return carousels;}
    public boolean schedulingEnabled(){return scheduling;}
    public boolean reelsEnabled(){return reels;}
    public boolean allowedFormat(String format){return enabled&&("POST".equals(format)||"STORY".equals(format)&&stories||"CAROUSEL".equals(format)&&carousels||"REEL".equals(format)&&reels);}
    public boolean allowedUsername(String username) { return enabled && allowed.contains(username); }
    public URI publicBaseUri() { if (!enabled) { throw invalid(); } return publicBase; }
    private static int port(URI uri) { return uri.getPort() == -1 ? 443 : uri.getPort(); }
    private static IllegalStateException invalid() {
        return new IllegalStateException("O envio real exige laboratório separado, Meta configurada, HTTPS e lista explícita de perfis de teste.");
    }
}
