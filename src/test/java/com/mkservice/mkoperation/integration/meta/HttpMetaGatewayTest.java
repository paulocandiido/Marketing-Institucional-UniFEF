package com.mkservice.mkoperation.integration.meta;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLDecoder;
import java.net.http.HttpRequest;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Flow;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic protocol fixtures only. No test contacts Meta or uses real credentials. */
class HttpMetaGatewayTest {
    private static final Instant NOW = Instant.parse("2026-10-26T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String SHORT_TOKEN = "synthetic-short-test-token";
    private static final String LONG_TOKEN = "synthetic-long-test-token";
    private final MetaSettings settings = new MetaSettings(MetaSettingsTest.configuredEnvironment());

    @Test
    void codeExchangeUsesOnlyOfficialHostsAndPreservesActuallyGrantedScopes() {
        for (String permissions : new String[]{
                "\"instagram_business_basic,instagram_business_content_publish\"",
                "[\"instagram_business_basic\",\"instagram_business_content_publish\"]"}) {
          for (boolean wrapped : new boolean[]{false, true}) {
            List<HttpRequest> requests = new ArrayList<>();
            HttpMetaGateway gateway = gateway(request -> {
                requests.add(request);
                String shortGrant = "{\"access_token\":\"" + SHORT_TOKEN + "\",\"permissions\":" + permissions + "}";
                return ok(requests.size() == 1
                        ? wrapped ? "{\"data\":[" + shortGrant + "]}" : shortGrant
                        : "{\"access_token\":\"" + LONG_TOKEN + "\",\"expires_in\":5184000}");
            });
            var grant = gateway.exchangeCode("synthetic-code");
            assertEquals(LONG_TOKEN, grant.accessToken());
            assertEquals(NOW, grant.issuedAt());
            assertEquals(NOW.plusSeconds(5184000), grant.expiresAt());
            assertEquals(MetaSettings.requiredScopes(), grant.scopes());
            assertFalse(grant.toString().contains(LONG_TOKEN));
            assertEquals(2, requests.size());
            HttpRequest first = requests.get(0);
            assertEquals("POST", first.method());
            assertEquals("https://api.instagram.com/oauth/access_token", first.uri().toString());
            String form = URLDecoder.decode(body(first), StandardCharsets.UTF_8);
            assertTrue(form.contains("grant_type=authorization_code"));
            assertTrue(form.contains("client_id=" + settings.appId()));
            assertTrue(form.contains("client_secret=" + settings.appSecret()));
            assertTrue(form.contains("redirect_uri=" + settings.redirectUri()));
            assertTrue(form.contains("code=synthetic-code"));
            assertEquals("GET", requests.get(1).method());
            assertEquals("graph.instagram.com", requests.get(1).uri().getHost());
            assertEquals("/access_token", requests.get(1).uri().getPath());
            assertTrue(requests.get(1).uri().getQuery().contains("grant_type=ig_exchange_token"));
            assertEquals(10, requests.get(1).timeout().orElseThrow().toSeconds());
          }
        }
    }

    @Test
    void missingGrantScopesAreNotInventedFromTheRequestedScopes() {
        var grant = gateway(request -> ok(request.uri().getHost().equals("api.instagram.com")
                ? "{\"access_token\":\"" + SHORT_TOKEN + "\"}"
                : "{\"access_token\":\"" + LONG_TOKEN + "\",\"expires_in\":120}"))
                .exchangeCode("synthetic-code");
        assertTrue(grant.scopes().isEmpty());
    }

    @Test
    void identityIsReadWithBearerHeaderAndNoTokenInTheGraphUrl() {
        HttpMetaGateway gateway = gateway(request -> {
            assertEquals("https://graph.instagram.com/v25.0/me?fields=user_id,username,account_type", request.uri().toString());
            assertEquals("Bearer " + LONG_TOKEN, request.headers().firstValue("Authorization").orElseThrow());
            assertFalse(request.uri().toString().contains(LONG_TOKEN));
            return ok("{\"user_id\":17841400000000,\"username\":\"curso.sistemas\",\"account_type\":\"BUSINESS\"}");
        });
        var identity = gateway.identity(LONG_TOKEN);
        assertEquals("17841400000000", identity.userId());
        assertEquals("curso.sistemas", identity.username());
        assertEquals("BUSINESS", identity.accountType());
        assertEquals(MetaGatewayException.Reason.INVALID_RESPONSE,
                assertThrows(MetaGatewayException.class, () -> gateway(request -> ok(
                        "{\"id\":\"17841400000000\",\"username\":\"curso.sistemas\",\"account_type\":\"PERSONAL\"}"))
                        .identity(LONG_TOKEN)).reason());
    }

    @Test
    void officialWrappedIdentityNormalizesProfessionalAccountTypes() {
        for (String accountType : List.of("Business", "Media_Creator")) {
            var identity = gateway(request -> ok("{\"data\":[{\"user_id\":\"17841400000000\","
                    + "\"username\":\"curso.sistemas\",\"account_type\":\"" + accountType + "\"}]}"))
                    .identity(LONG_TOKEN);
            assertEquals("17841400000000", identity.userId());
            assertEquals(accountType.toUpperCase(java.util.Locale.ROOT), identity.accountType());
        }
        // id is app-scoped; never replace the requested professional user_id with it.
        assertThrows(MetaGatewayException.class, () -> gateway(request -> ok(
                "{\"id\":\"17841400000000\",\"username\":\"curso.sistemas\",\"account_type\":\"Business\"}"))
                .identity(LONG_TOKEN));
    }

    @Test
    void emptyMultipleAndAmbiguousWrappedIdentitiesOrGrantsAreRejected() {
        for (String body : List.of(
                "{\"data\":[]}",
                "{\"data\":[{},{}]}",
                "{\"data\":{\"access_token\":\"" + SHORT_TOKEN + "\"}}",
                "{\"data\":[{\"access_token\":\"" + SHORT_TOKEN + "\"}],\"access_token\":\"" + LONG_TOKEN + "\"}",
                "{\"data\":[{\"data\":[{}]}]}")) {
            List<HttpRequest> requests = new ArrayList<>();
            HttpMetaGateway gateway = gateway(request -> { requests.add(request); return ok(body); });
            MetaGatewayException failure = assertThrows(MetaGatewayException.class, () -> gateway.exchangeCode("synthetic-code"));
            assertEquals(1, requests.size());
            assertEquals(MetaGatewayException.Reason.INVALID_RESPONSE, failure.reason());
            assertSanitized(failure);
            assertThrows(MetaGatewayException.class, () -> gateway.identity(LONG_TOKEN));
        }
    }

    @Test
    void refreshUsesReportedExpiryAndDoesNotAssertNewPermissions() {
        var grant = gateway(request -> {
            assertEquals("graph.instagram.com", request.uri().getHost());
            assertEquals("/refresh_access_token", request.uri().getPath());
            assertEquals("GET", request.method());
            assertTrue(request.uri().getQuery().contains("grant_type=ig_refresh_token"));
            return ok("{\"access_token\":\"synthetic-refreshed-token\",\"expires_in\":5000000}");
        }).refresh(LONG_TOKEN);
        assertEquals(NOW.plusSeconds(5000000), grant.expiresAt());
        assertEquals("synthetic-refreshed-token", grant.accessToken());
        assertTrue(grant.scopes().isEmpty());
    }

    @Test
    void malformedResponsesRedirectsAndUpstreamErrorsNeverEscapeTheirSanitizedCategory() {
        assertFailure(302, "redirect-with-secret-" + LONG_TOKEN, MetaGatewayException.Reason.INVALID_RESPONSE);
        assertFailure(401, "{\"error\":\"" + LONG_TOKEN + "\"}", MetaGatewayException.Reason.AUTHORIZATION);
        assertFailure(503, "{\"error\":\"" + LONG_TOKEN + "\"}", MetaGatewayException.Reason.UNAVAILABLE);
        assertFailure(200, "not-json-" + LONG_TOKEN, MetaGatewayException.Reason.INVALID_RESPONSE);
        assertFailure(200, "x".repeat(65537), MetaGatewayException.Reason.INVALID_RESPONSE);
        assertFailure(200, "{\"username\":\"curso.sistemas\"}", MetaGatewayException.Reason.INVALID_RESPONSE);
        MetaGatewayException exception = assertThrows(MetaGatewayException.class,
                () -> gateway(request -> { throw new IOException("network failure at " + request.uri() + LONG_TOKEN); }).identity(LONG_TOKEN));
        assertEquals(MetaGatewayException.Reason.UNAVAILABLE, exception.reason());
        assertSanitized(exception);
    }

    @Test
    void expiryMustBePresentAndPositiveInsteadOfAssumingSixtyDays() {
        for (String expiry : new String[]{"0", "-1", "\"5184000\"", "999999999999999999999999"}) {
            MetaGatewayException exception = assertThrows(MetaGatewayException.class, () -> gateway(request -> ok(
                    "{\"access_token\":\"" + LONG_TOKEN + "\",\"expires_in\":" + expiry + "}")).refresh(LONG_TOKEN));
            assertEquals(MetaGatewayException.Reason.INVALID_RESPONSE, exception.reason());
            assertSanitized(exception);
        }
    }

    @Test
    void disabledIntegrationAndInvalidHeadersDoNotReachTheTransport() {
        HttpMetaGateway.Transport forbidden = request -> { throw new AssertionError("Network must not run"); };
        HttpMetaGateway disabled = new HttpMetaGateway(new MetaSettings(new MockEnvironment()), forbidden, CLOCK);
        assertThrows(MetaGatewayException.class, () -> disabled.exchangeCode("synthetic-code"));
        assertThrows(MetaGatewayException.class, () -> disabled.identity(LONG_TOKEN));
        assertThrows(MetaGatewayException.class, () -> disabled.refresh(LONG_TOKEN));
        assertThrows(MetaGatewayException.class, () -> gateway(forbidden).identity("invalid\r\nheader"));
    }

    @Test
    void anIncompleteResponseBodyIsCancelledAtTheEndToEndDeadline() throws Exception {
        CompletableFuture<String> incompleteBody = new CompletableFuture<>();
        IOException timeout = assertThrows(IOException.class,
                () -> HttpMetaGateway.completeWithin(incompleteBody, Duration.ZERO));
        assertTrue(incompleteBody.isCancelled());
        assertNull(timeout.getCause());
        assertEquals("complete-body", HttpMetaGateway.completeWithin(
                CompletableFuture.completedFuture("complete-body"), Duration.ofSeconds(1)));

        CompletableFuture<String> failed = CompletableFuture.failedFuture(new IllegalStateException(LONG_TOKEN));
        IOException failure = assertThrows(IOException.class,
                () -> HttpMetaGateway.completeWithin(failed, Duration.ofSeconds(1)));
        assertFalse(failure.toString().contains(LONG_TOKEN));
        assertNull(failure.getCause());
    }

    @Test
    void interruptionCancelsTheExchangeAndRestoresTheCallingThreadInterrupt() {
        CompletableFuture<String> pending = new CompletableFuture<>();
        try {
            Thread.currentThread().interrupt();
            assertThrows(InterruptedException.class,
                    () -> HttpMetaGateway.completeWithin(pending, Duration.ofSeconds(1)));
            assertTrue(pending.isCancelled());
            MetaGatewayException exception = assertThrows(MetaGatewayException.class,
                    () -> gateway(request -> { throw new InterruptedException(LONG_TOKEN); }).identity(LONG_TOKEN));
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(MetaGatewayException.Reason.UNAVAILABLE, exception.reason());
            assertSanitized(exception);
        } finally {
            Thread.interrupted();
        }
    }

    private void assertFailure(int status, String body, MetaGatewayException.Reason reason) {
        MetaGatewayException exception = assertThrows(MetaGatewayException.class,
                () -> gateway(request -> new HttpMetaGateway.RawResponse(status, body.getBytes(StandardCharsets.UTF_8))).identity(LONG_TOKEN));
        assertEquals(reason, exception.reason());
        assertSanitized(exception);
    }

    private static void assertSanitized(MetaGatewayException exception) {
        assertFalse(exception.toString().contains(LONG_TOKEN));
        assertFalse(exception.toString().contains("synthetic-test-app-secret"));
        assertFalse(exception.toString().contains("https://"));
        assertNull(exception.getCause());
    }

    private HttpMetaGateway gateway(HttpMetaGateway.Transport transport) { return new HttpMetaGateway(settings, transport, CLOCK); }
    private static HttpMetaGateway.RawResponse ok(String body) { return new HttpMetaGateway.RawResponse(200, body.getBytes(StandardCharsets.UTF_8)); }

    private static String body(HttpRequest request) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>() {
            @Override public void onSubscribe(Flow.Subscription subscription) { subscription.request(Long.MAX_VALUE); }
            @Override public void onNext(ByteBuffer buffer) {
                byte[] next = new byte[buffer.remaining()];
                buffer.get(next);
                bytes.writeBytes(next);
            }
            @Override public void onError(Throwable error) { throw new AssertionError("Could not inspect synthetic request body"); }
            @Override public void onComplete() { }
        });
        return bytes.toString(StandardCharsets.UTF_8);
    }
}
