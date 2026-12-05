package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.integration.meta.MetaSettings;
import com.mkservice.mkoperation.integration.meta.InstagramTestScope;
import java.net.URI;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class RealPublishingSettingsTest {
    @Test
    void defaultConfigurationCannotUpgradeTheDemonstrationIntoLivePublishing() {
        MockEnvironment environment = new MockEnvironment();
        var settings = new RealPublishingSettings(environment, new MetaSettings(environment));
        assertFalse(settings.enabled());
        assertFalse(settings.allowedUsername("curso.lab"));
        assertThrows(IllegalStateException.class, settings::publicBaseUri);
    }

    @Test
    void newExternalEffectsRequireSeparateExplicitOptInsEvenInAnEnabledLaboratory() {
        var defaults=new RealPublishingSettings(configured(),new MetaSettings(configured()));
        assertTrue(defaults.allowedFormat("POST"));
        assertFalse(defaults.allowedFormat("STORY"));
        assertFalse(defaults.allowedFormat("CAROUSEL"));
        assertFalse(defaults.allowedFormat("REEL"));assertFalse(defaults.reelsEnabled());
        assertFalse(defaults.schedulingEnabled());
        var environment=configured().withProperty("mkoperation.real-publishing.stories-enabled","true")
                .withProperty("mkoperation.real-publishing.carousels-enabled","true")
                .withProperty("mkoperation.real-publishing.scheduling-enabled","true")
                .withProperty("mkoperation.real-publishing.reels-enabled","true");
        var explicit=new RealPublishingSettings(environment,new MetaSettings(environment));
        assertTrue(explicit.allowedFormat("STORY"));assertTrue(explicit.allowedFormat("CAROUSEL"));assertTrue(explicit.schedulingEnabled());
        assertTrue(explicit.allowedFormat("REEL"));
        environment.setProperty("mkoperation.real-publishing.enabled","false");
        var disabled=new RealPublishingSettings(environment,new MetaSettings(environment));
        assertFalse(disabled.storiesEnabled());assertFalse(disabled.carouselsEnabled());assertFalse(disabled.schedulingEnabled());
        assertFalse(disabled.reelsEnabled());assertFalse(disabled.allowedFormat("REEL"));
    }

    @Test
    void liveModeRequiresTheSeparateLaboratoryOrExplicitTestProfile() {
        MockEnvironment environment = configured();
        environment.setActiveProfiles("local-demo", "instagram-lab");
        assertRejected(environment);
        environment.setActiveProfiles("production");
        assertRejected(environment);
        environment.setActiveProfiles("test");
        assertTrue(new RealPublishingSettings(environment, new MetaSettings(environment)).enabled());
    }

    @Test
    void configuredLaboratoryUsesOnlyTheExplicitlySelectedProfiles() {
        MockEnvironment environment = configured().withProperty("mkoperation.real-publishing.allowed-usernames", " CURSO.LAB , oficial.lab ");
        var settings = new RealPublishingSettings(environment, new MetaSettings(environment));
        assertTrue(settings.enabled());
        assertTrue(settings.allowedUsername("curso.lab"));
        assertTrue(settings.allowedUsername("oficial.lab"));
        assertFalse(settings.allowedUsername("outro.curso"));
        assertEquals(URI.create("https://mkoperation.example"), settings.publicBaseUri());
        assertFalse(settings.connectionScopeRestricted());
    }

    @Test
    void linuxRehearsalAcceptsOnlyTheTwoOwnerApprovedUsernames() {
        var environment = configured().withProperty("mkoperation.real-publishing.allowed-usernames",
                " INSTITUICAOFEF , CURSO.SISTEMAS ");
        environment.setActiveProfiles(InstagramTestScope.PROFILE);
        var settings = new RealPublishingSettings(environment, new MetaSettings(environment));
        assertTrue(settings.enabled());
        assertTrue(settings.connectionScopeRestricted());
        assertTrue(settings.allowedUsername("curso.sistemas"));
        assertTrue(settings.allowedUsername("instituicaofef"));
        assertFalse(settings.allowedUsername("sistemas.unifef"));
        assertFalse(settings.allowedUsername("engproducao.unifef"));
        assertFalse(settings.allowedUsername("outro.curso"));
        assertFalse(settings.allowedUsername("unifef"));
    }

    @Test
    void linuxRehearsalCannotWidenOrPartiallyReplaceItsFixedAllowlist() {
        for (String list : new String[]{"", "curso.sistemas", "instituicaofef",
                "curso.sistemas,instituicaofef,outro.curso", "curso.sistemas,unifef",
                "curso.lab,oficial.lab"}) {
            var environment = configured().withProperty("mkoperation.real-publishing.allowed-usernames", list);
            environment.setActiveProfiles(InstagramTestScope.PROFILE);
            assertRejected(environment);
        }
    }

    @Test
    void disablingRealPublishingCannotRemoveTheLinuxConnectionScopeGuard() {
        var environment = new MockEnvironment().withProperty("mkoperation.real-publishing.allowed-usernames",
                "curso.sistemas,instituicaofef");
        environment.setActiveProfiles(InstagramTestScope.PROFILE);
        var settings = new RealPublishingSettings(environment, new MetaSettings(environment));
        assertFalse(settings.enabled());
        assertTrue(settings.connectionScopeRestricted());
        assertFalse(settings.allowedUsername("curso.sistemas"));
        assertRejected(environment.withProperty("mkoperation.real-publishing.allowed-usernames", ""));
        environment.setActiveProfiles("test");
        assertFalse(new RealPublishingSettings(environment, new MetaSettings(environment)).connectionScopeRestricted());
    }

    @Test
    void liveModeCannotRunWithoutMetaOrAnUnambiguousPublicHttpsOrigin() {
        assertRejected(configured().withProperty("mkoperation.meta.enabled", "false"));
        for (String base : new String[]{
                "http://mkoperation.example", "https://another.example", "https://mkoperation.example:444",
                "https://user:synthetic-password@mkoperation.example", "https://mkoperation.example/private",
                "https://mkoperation.example?access_token=synthetic", "https://mkoperation.example#fragment"}) {
            assertRejected(configured().withProperty("mkoperation.real-publishing.public-base-uri", base));
        }
        for (String host : new String[]{"localhost", "127.0.0.1", "[::1]"}) {
            MockEnvironment environment = configured()
                    .withProperty("mkoperation.real-publishing.public-base-uri", "https://" + host)
                    .withProperty("mkoperation.meta.redirect-uri", "https://" + host + "/api/meta/instagram/callback");
            assertRejected(environment);
        }
    }

    @Test
    void emptyOrMalformedAllowlistIsNotTreatedAsPermissionForEveryProfile() {
        for (String names : new String[]{"", " ", ",", "curso.lab,@bad", "@curso.lab", "https://instagram.com/curso.lab", "x".repeat(31)}) {
            assertRejected(configured().withProperty("mkoperation.real-publishing.allowed-usernames", names));
        }
    }

    private static MockEnvironment configured() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("mkoperation.meta.enabled", "true")
                .withProperty("mkoperation.meta.instagram-app-id", "12345")
                .withProperty("mkoperation.meta.instagram-app-secret", "synthetic-settings-secret")
                .withProperty("mkoperation.meta.redirect-uri", "https://mkoperation.example/api/meta/instagram/callback")
                .withProperty("mkoperation.meta.graph-version", "v26.0")
                .withProperty("mkoperation.meta.token-key", Base64.getEncoder().encodeToString(new byte[32]))
                .withProperty("mkoperation.real-publishing.enabled", "true")
                .withProperty("mkoperation.real-publishing.allowed-usernames", "curso.lab,oficial.lab")
                .withProperty("mkoperation.real-publishing.public-base-uri", "https://mkoperation.example");
        environment.setActiveProfiles("instagram-lab");
        return environment;
    }

    private static void assertRejected(MockEnvironment environment) {
        Exception failure = assertThrows(IllegalStateException.class,
                () -> new RealPublishingSettings(environment, new MetaSettings(environment)));
        assertFalse(failure.toString().contains("synthetic-settings-secret"));
    }
}
