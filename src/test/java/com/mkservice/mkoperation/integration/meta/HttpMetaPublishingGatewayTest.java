package com.mkservice.mkoperation.integration.meta;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpRequest;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Flow;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

/** All responses and credentials are synthetic. These tests never call Meta or publish a post. */
class HttpMetaPublishingGatewayTest {
    private static final String TOKEN = "synthetic-publishing-token";
    private static final String USER_ID = "17841400000000";
    private static final String CONTAINER_ID = "17889615691921648";
    private static final String MEDIA_ID = "17918920912340654";
    private final MetaSettings settings = new MetaSettings(MetaSettingsTest.configuredEnvironment());
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void reelUsesVideoUrlAndNeverAnImageContainerOrTokenInTheUrl(){
        var reel=gateway(request->{
            assertEquals("https://graph.instagram.com/v25.0/"+USER_ID+"/media",request.uri().toString());
            assertEquals("Bearer "+TOKEN,request.headers().firstValue("Authorization").orElseThrow());
            var payload=json.readTree(body(request));
            assertEquals("REELS",payload.get("media_type").asText());
            assertEquals("https://media.example.test/video.mp4?lease=synthetic",payload.get("video_url").asText());
            assertEquals("Legenda do vídeo",payload.get("caption").asText());
            assertTrue(payload.get("share_to_feed").asBoolean());
            assertFalse(payload.has("image_url"));assertFalse(payload.has("access_token"));
            return ok("{\"id\":\""+CONTAINER_ID+"\"}");
        });
        assertEquals(CONTAINER_ID,reel.createReel(TOKEN,USER_ID,"https://media.example.test/video.mp4?lease=synthetic","Legenda do vídeo"));
        var forbidden=gateway(request->{throw new AssertionError("No live network");});
        assertThrows(MetaPublishingException.class,()->forbidden.createReel(TOKEN,USER_ID,"http://media.example.test/video.mp4",""));
    }

    @Test
    void createsOnlyOneImageContainerWithJsonPayloadAndBearerHeader() throws Exception {
        HttpMetaPublishingGateway gateway = gateway(request -> {
            assertEquals("POST", request.method());
            assertEquals("https://graph.instagram.com/v25.0/" + USER_ID + "/media", request.uri().toString());
            assertEquals("Bearer " + TOKEN, request.headers().firstValue("Authorization").orElseThrow());
            assertEquals("application/json", request.headers().firstValue("Content-Type").orElseThrow());
            assertFalse(request.uri().toString().contains(TOKEN));
            assertEquals(10, request.timeout().orElseThrow().toSeconds());
            var payload = json.readTree(body(request));
            assertEquals("https://media.example.test/test.jpg?lease=synthetic", payload.get("image_url").asText());
            assertEquals("Teste de publicação\nLegenda com acento.", payload.get("caption").asText());
            assertFalse(payload.has("access_token"));
            assertFalse(payload.has("media_type"));
            return ok("{\"id\":\"" + CONTAINER_ID + "\"}");
        });
        assertEquals(CONTAINER_ID, gateway.createImage(TOKEN, USER_ID,
                "https://media.example.test/test.jpg?lease=synthetic", "Teste de publicação\nLegenda com acento."));
    }

    @Test
    void storyAndCarouselChildrenHaveDistinctPayloadsWithoutFeedCaptions() {
        var story=gateway(request->{
            var payload=json.readTree(body(request));
            assertEquals("STORIES",payload.get("media_type").asText());
            assertFalse(payload.has("caption"));assertFalse(payload.has("is_carousel_item"));
            return ok("{\"id\":\""+CONTAINER_ID+"\"}");
        });
        assertEquals(CONTAINER_ID,story.createStory(TOKEN,USER_ID,"https://media.example.test/story.jpg"));
        var child=gateway(request->{
            var payload=json.readTree(body(request));
            assertTrue(payload.get("is_carousel_item").isBoolean());assertTrue(payload.get("is_carousel_item").asBoolean());
            assertFalse(payload.has("caption"));assertFalse(payload.has("media_type"));
            return ok("{\"id\":\""+CONTAINER_ID+"\"}");
        });
        assertEquals(CONTAINER_ID,child.createCarouselItem(TOKEN,USER_ID,"https://media.example.test/slide.jpg"));
    }

    @Test
    void carouselParentPreservesOrderedChildrenAndRejectsInvalidListsWithoutNetwork() {
        var parent=gateway(request->{
            var payload=json.readTree(body(request));
            assertEquals("CAROUSEL",payload.get("media_type").asText());
            assertEquals("111,222,333",payload.get("children").asText());
            assertEquals("Legenda",payload.get("caption").asText());
            return ok("{\"id\":\""+CONTAINER_ID+"\"}");
        });
        assertEquals(CONTAINER_ID,parent.createCarousel(TOKEN,USER_ID,List.of("111","222","333"),"Legenda"));
        var forbidden=gateway(request->{throw new AssertionError("No live network");});
        for(var ids:List.of(List.<String>of(),List.of("111"),List.of("111","111"),List.of("111","../bad"),java.util.stream.IntStream.range(0,11).mapToObj(String::valueOf).toList())){
            assertThrows(MetaPublishingException.class,()->forbidden.createCarousel(TOKEN,USER_ID,ids,""));
        }
        assertThrows(MetaPublishingException.class,()->forbidden.createStory(TOKEN,USER_ID,"http://media.example/story.jpg"));
    }

    @Test
    void readsOnlyDocumentedContainerStatesAndNeverTreatsThemAsAMediaReceipt() {
        for (var state : MetaPublishingGateway.ContainerState.values()) {
            HttpMetaPublishingGateway gateway = gateway(request -> {
                assertEquals("GET", request.method());
                assertEquals("/v25.0/" + CONTAINER_ID, request.uri().getPath());
                assertEquals("fields=status_code", request.uri().getQuery());
                return ok("{\"id\":\"" + CONTAINER_ID + "\",\"status_code\":\"" + state + "\"}");
            });
            assertEquals(state, gateway.container(TOKEN, CONTAINER_ID));
        }
        assertThrows(MetaPublishingException.class,
                () -> gateway(request -> ok("{\"status_code\":\"SUCCESS\"}")).container(TOKEN, CONTAINER_ID));
        assertThrows(MetaPublishingException.class,
                () -> gateway(request -> ok("{\"id\":\"999\",\"status_code\":\"PUBLISHED\"}")).container(TOKEN, CONTAINER_ID));
    }

    @Test
    void publishingReturnsOnlyTheRealMediaIdUntilTheReceiptIsRead() throws Exception {
        HttpMetaPublishingGateway gateway = gateway(request -> {
            assertEquals("POST", request.method());
            assertEquals("/v25.0/" + USER_ID + "/media_publish", request.uri().getPath());
            assertNull(request.uri().getQuery());
            assertEquals(CONTAINER_ID, json.readTree(body(request)).get("creation_id").asText());
            return ok("{\"id\":\"" + MEDIA_ID + "\"}");
        });
        var published = gateway.publish(TOKEN, USER_ID, CONTAINER_ID);
        assertEquals(MEDIA_ID, published.mediaId());
        assertNull(published.permalink());
        assertNull(published.username());
    }

    @Test
    void readsAReceiptForTheExactMediaAndDiscardsUntrustedPermalinks() {
        for (String host : List.of("instagram.com", "www.instagram.com")) {
            var receipt = gateway(request -> {
                assertEquals("GET", request.method());
                assertEquals("https://graph.instagram.com/v25.0/" + MEDIA_ID + "?fields=id,permalink,username,caption,media_type,media_product_type,timestamp", request.uri().toString());
                return ok("{\"id\":\"" + MEDIA_ID + "\",\"username\":\"Curso.Sistemas\",\"permalink\":\"https://" + host + "/p/test/\"}");
            }).receipt(TOKEN, MEDIA_ID);
            assertEquals("curso.sistemas", receipt.username());
            assertEquals("https://" + host + "/p/test/", receipt.permalink());
        }
        for (String value : List.of("https://instagram.com.evil.test/p/test/", "http://www.instagram.com/p/test/",
                "https://user:password@www.instagram.com/p/test/", "https://www.instagram.com:444/p/test/", "javascript:alert(1)")) {
            assertNull(gateway(request -> ok("{\"id\":\"" + MEDIA_ID + "\",\"permalink\":\"" + value + "\"}"))
                    .receipt(TOKEN, MEDIA_ID).permalink());
        }
        var minimal = gateway(request -> ok("{\"id\":\"" + MEDIA_ID + "\"}")).receipt(TOKEN, MEDIA_ID);
        assertNull(minimal.permalink());
        assertNull(minimal.username());
        assertThrows(MetaPublishingException.class,
                () -> gateway(request -> ok("{\"id\":\"999\"}")).receipt(TOKEN, MEDIA_ID));
    }

    @Test
    void publishingWithoutAnAcknowledgedMediaIdRemainsUnknownAndCannotBeBlindlyRetried() {
        for (HttpMetaGateway.RawResponse response : List.of(
                raw(200, "{}"), raw(200, "not-json"), raw(200, "{\"id\":\"not-a-media-id\"}"),
                raw(200, "x".repeat(65537)), raw(302, "{}"), raw(429, "{}"), raw(503, "{\"error\":\"" + TOKEN + "\"}"))) {
            MetaPublishingException failure = assertThrows(MetaPublishingException.class,
                    () -> gateway(request -> response).publish(TOKEN, USER_ID, CONTAINER_ID));
            assertEquals(MetaPublishingException.Reason.UNKNOWN_OUTCOME, failure.reason());
            sanitized(failure);
        }
        MetaPublishingException networkFailure = assertThrows(MetaPublishingException.class,
                () -> gateway(request -> { throw new IOException(TOKEN + " " + request.uri()); })
                        .publish(TOKEN, USER_ID, CONTAINER_ID));
        assertEquals(MetaPublishingException.Reason.UNKNOWN_OUTCOME, networkFailure.reason());
        sanitized(networkFailure);
        MetaPublishingException prepareFailure = assertThrows(MetaPublishingException.class,
                () -> gateway(request -> { throw new IOException(TOKEN); })
                        .createImage(TOKEN, USER_ID, "https://media.example.test/test.jpg", ""));
        assertEquals(MetaPublishingException.Reason.UNAVAILABLE, prepareFailure.reason());
    }

    @Test
    void explicitProviderRejectionsAndAuthorizationFailuresRemainSanitized() {
        for (Map.Entry<Integer, MetaPublishingException.Reason> fixture : Map.of(
                100, MetaPublishingException.Reason.REJECTED,
                190, MetaPublishingException.Reason.AUTHORIZATION).entrySet()) {
            var failure = assertThrows(MetaPublishingException.class, () -> gateway(request -> raw(400,
                    "{\"error\":{\"code\":" + fixture.getKey() + ",\"message\":\"" + TOKEN + "\"}}"))
                    .publish(TOKEN, USER_ID, CONTAINER_ID));
            assertEquals(fixture.getValue(), failure.reason());
            sanitized(failure);
        }
        for (int status : List.of(401, 403)) {
            var failure = assertThrows(MetaPublishingException.class,
                    () -> gateway(request -> raw(status, TOKEN)).publish(TOKEN, USER_ID, CONTAINER_ID));
            assertEquals(MetaPublishingException.Reason.AUTHORIZATION, failure.reason());
            sanitized(failure);
        }
    }

    @Test
    void disabledConfigurationAndInvalidInputsNeverReachTheTransport() {
        HttpMetaGateway.Transport forbidden = request -> { throw new AssertionError("No live network in this test"); };
        var disabled = new HttpMetaPublishingGateway(new MetaSettings(new MockEnvironment()), forbidden);
        assertThrows(MetaPublishingException.class, () -> disabled.createImage(TOKEN, USER_ID, "https://media.example.test/a.jpg", ""));
        assertThrows(MetaPublishingException.class, () -> disabled.container(TOKEN, CONTAINER_ID));
        assertThrows(MetaPublishingException.class, () -> disabled.publish(TOKEN, USER_ID, CONTAINER_ID));
        assertThrows(MetaPublishingException.class, () -> disabled.receipt(TOKEN, MEDIA_ID));
        for (String uri : List.of("http://media.example.test/a.jpg", "https://user:password@media.example.test/a.jpg", "javascript:alert(1)")) {
            assertThrows(MetaPublishingException.class, () -> gateway(forbidden).createImage(TOKEN, USER_ID, uri, ""));
        }
        assertThrows(MetaPublishingException.class, () -> gateway(forbidden).publish("injected\r\nheader", USER_ID, CONTAINER_ID));
        assertThrows(MetaPublishingException.class, () -> gateway(forbidden).publish(TOKEN, "../me", CONTAINER_ID));
        assertThrows(MetaPublishingException.class, () -> gateway(forbidden).createImage(TOKEN, USER_ID,
                "https://media.example.test/a.jpg", "x".repeat(2201)));
    }

    @Test void numericProviderDiagnosticsNeverIncludeProviderTextOrCredentials(){
        var failure=assertThrows(MetaPublishingException.class,()->gateway(request->raw(400,
                "{\"error\":{\"code\":9004,\"error_subcode\":2207052,\"message\":\""+TOKEN+" https://private.example/secret\",\"error_user_msg\":\""+TOKEN+"\",\"fbtrace_id\":\""+TOKEN+"\"}}"))
                .createImage(TOKEN,USER_ID,"https://media.example.test/photo.jpg",""));
        assertEquals(9004,failure.providerCode());assertEquals(2207052,failure.providerSubcode());
        assertEquals("META_API_9004_2207052",failure.diagnosticCode("MEDIA_FAILED"));
        assertTrue(failure.getMessage().contains("baixar a mídia"));sanitized(failure);
    }

    @Test void permissionFailuresAreDistinguishedFromInvalidMedia(){
        for(int code:List.of(10,190,200)){
            var failure=assertThrows(MetaPublishingException.class,()->gateway(request->raw(400,
                    "{\"error\":{\"code\":"+code+",\"message\":\""+TOKEN+"\"}}"))
                    .createImage(TOKEN,USER_ID,"https://media.example.test/photo.jpg",""));
            assertEquals(MetaPublishingException.Reason.AUTHORIZATION,failure.reason());
            assertEquals("META_API_"+code,failure.diagnosticCode("MEDIA_FAILED"));sanitized(failure);
        }
    }

    @Test void invalidOrUnboundedErrorCodesCannotBeCopiedIntoDiagnostics(){
        for(String code:List.of("-1","999999999999999999999","\"injected\"")){
            var failure=assertThrows(MetaPublishingException.class,()->gateway(request->raw(400,
                    "{\"error\":{\"code\":"+code+",\"error_subcode\":\""+TOKEN+"\",\"message\":\""+TOKEN+"\"}}"))
                    .createImage(TOKEN,USER_ID,"https://media.example.test/photo.jpg",""));
            assertNull(failure.providerCode());assertNull(failure.providerSubcode());
            assertEquals("MEDIA_FAILED",failure.diagnosticCode("MEDIA_FAILED"));sanitized(failure);
        }
    }

    @Test
    void jpegFeedLimitsAreCheckedBeforeSendingMediaToMeta() {
        MetaImageRequirements.validate(1080, 1080, 1000, "image/jpeg");
        MetaImageRequirements.validate(1440, 1800, MetaImageRequirements.MAX_BYTES, "image/jpeg");
        MetaImageRequirements.validate(955, 500, 1000, "image/jpeg");
        for (int[] dimensions : List.of(new int[]{319, 319}, new int[]{1441, 1441}, new int[]{1000, 1251},
                new int[]{956, 500}, new int[]{1000, 0})) {
            assertThrows(MetaPublishingException.class, () -> MetaImageRequirements.validate(dimensions[0], dimensions[1], 1000, "image/jpeg"));
        }
        assertThrows(MetaPublishingException.class, () -> MetaImageRequirements.validate(1080, 1080, 1, "image/png"));
        assertThrows(MetaPublishingException.class, () -> MetaImageRequirements.validate(1080, 1080, MetaImageRequirements.MAX_BYTES + 1, "image/jpeg"));
        assertThrows(MetaPublishingException.class, () -> MetaImageRequirements.caption("#teste ".repeat(31)));
        assertThrows(MetaPublishingException.class, () -> MetaImageRequirements.caption("@perfil ".repeat(21)));
        assertEquals("", MetaImageRequirements.caption(null));
    }

    @Test
    void interruptedPublishRestoresInterruptAndRequiresReconciliation() {
        try {
            var failure = assertThrows(MetaPublishingException.class,
                    () -> gateway(request -> { throw new InterruptedException(TOKEN); }).publish(TOKEN, USER_ID, CONTAINER_ID));
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(MetaPublishingException.Reason.UNKNOWN_OUTCOME, failure.reason());
            sanitized(failure);
        } finally { Thread.interrupted(); }
    }

    private HttpMetaPublishingGateway gateway(HttpMetaGateway.Transport transport) { return new HttpMetaPublishingGateway(settings, transport); }
    private static HttpMetaGateway.RawResponse ok(String body) { return raw(200, body); }
    private static HttpMetaGateway.RawResponse raw(int status, String body) { return new HttpMetaGateway.RawResponse(status, body.getBytes(StandardCharsets.UTF_8)); }
    private static void sanitized(MetaPublishingException failure) {
        assertNull(failure.getCause());
        assertFalse(failure.toString().contains(TOKEN));
        assertFalse(failure.toString().contains("https://"));
    }
    private static String body(HttpRequest request) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>() {
            @Override public void onSubscribe(Flow.Subscription subscription) { subscription.request(Long.MAX_VALUE); }
            @Override public void onNext(ByteBuffer buffer) {
                byte[] next = new byte[buffer.remaining()];
                buffer.get(next);
                bytes.writeBytes(next);
            }
            @Override public void onError(Throwable error) { throw new AssertionError("Synthetic body could not be read"); }
            @Override public void onComplete() { }
        });
        return bytes.toString(StandardCharsets.UTF_8);
    }
}
