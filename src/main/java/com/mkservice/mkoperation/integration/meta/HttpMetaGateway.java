package com.mkservice.mkoperation.integration.meta;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Fixed Meta endpoints only. Neither request URIs nor upstream bodies may be logged. */
@Component
public final class HttpMetaGateway implements MetaGateway {
    private static final int RESPONSE_LIMIT = 65536;
    private static final String GRAPH = "https://graph.instagram.com";
    private final MetaSettings settings;
    private final Transport transport;
    private final Clock clock;
    private final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    public HttpMetaGateway(MetaSettings settings) {
        this(settings, defaultTransport(), Clock.systemUTC());
    }

    HttpMetaGateway(MetaSettings settings, Transport transport, Clock clock) {
        this.settings = settings;
        this.transport = transport;
        this.clock = clock;
    }

    @Override
    public Grant exchangeCode(String code) {
        requireEnabled();
        if (code == null || code.isBlank() || code.length() > 4096 || hasControl(code)) { throw invalid(); }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", settings.appId());
        form.put("client_secret", settings.appSecret());
        form.put("grant_type", "authorization_code");
        form.put("redirect_uri", settings.redirectUri().toString());
        form.put("code", code);
        JsonNode shortLived = singleObject(request(HttpRequest.newBuilder(URI.create("https://api.instagram.com/oauth/access_token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(encode(form)))));
        String shortToken = token(shortLived);
        Set<String> scopes = scopes(shortLived.get("permissions"));
        // Meta's token exchange/refresh references use these GET query parameters.
        // They stay exclusively on the server; no URL or upstream exception is propagated.
        Map<String, String> exchange = new LinkedHashMap<>();
        exchange.put("grant_type", "ig_exchange_token");
        exchange.put("client_secret", settings.appSecret());
        exchange.put("access_token", shortToken);
        JsonNode longLived = request(HttpRequest.newBuilder(URI.create(GRAPH + "/access_token?" + encode(exchange))).GET());
        return grant(longLived, scopes);
    }

    @Override
    public Identity identity(String accessToken) {
        requireEnabled();
        validateToken(accessToken);
        JsonNode node = singleObject(request(HttpRequest.newBuilder(URI.create(GRAPH + "/" + settings.graphVersion()
                        + "/me?fields=user_id,username,account_type"))
                .header("Authorization", "Bearer " + accessToken).GET()));
        String id = text(node, "user_id");
        String username = text(node, "username");
        String type = text(node, "account_type");
        if (type != null) { type = type.strip().toUpperCase(Locale.ROOT); }
        if (id == null || !id.matches("[0-9]{1,100}") || username == null
                || !username.matches("[A-Za-z0-9._]{1,100}") || type == null
                || !Set.of("BUSINESS", "MEDIA_CREATOR").contains(type)) { throw invalid(); }
        return new Identity(id, username, type);
    }

    @Override
    public Grant refresh(String accessToken) {
        requireEnabled();
        validateToken(accessToken);
        JsonNode node = request(HttpRequest.newBuilder(URI.create(GRAPH + "/refresh_access_token?"
                + encode(Map.of("grant_type", "ig_refresh_token", "access_token", accessToken)))).GET());
        // Refresh does not prove new scopes; retain the separately verified original grant at the service layer.
        return grant(node, Set.of());
    }

    private Grant grant(JsonNode node, Set<String> scopes) {
        String token = token(node);
        JsonNode lifetime = node.get("expires_in");
        if (lifetime == null || !lifetime.isIntegralNumber() || !lifetime.canConvertToLong()) { throw invalid(); }
        long seconds = lifetime.asLong();
        if (seconds <= 0 || seconds > Duration.ofDays(366).toSeconds()) { throw invalid(); }
        Instant issued = clock.instant();
        return new Grant(token, issued, issued.plusSeconds(seconds), scopes);
    }

    private JsonNode request(HttpRequest.Builder builder) {
        try {
            HttpRequest request = builder.timeout(Duration.ofSeconds(10)).header("Accept", "application/json").build();
            RawResponse response = transport.execute(request);
            if (response.status() == 400 || response.status() == 401 || response.status() == 403) {
                throw new MetaGatewayException(MetaGatewayException.Reason.AUTHORIZATION);
            }
            if (response.status() == 429 || response.status() >= 500) {
                throw new MetaGatewayException(MetaGatewayException.Reason.UNAVAILABLE);
            }
            if (response.status() < 200 || response.status() >= 300 || response.body() == null
                    || response.body().length > RESPONSE_LIMIT) { throw invalid(); }
            JsonNode node = json.readTree(response.body());
            if (node == null || !node.isObject()) { throw invalid(); }
            if (node.has("error")) { throw new MetaGatewayException(MetaGatewayException.Reason.AUTHORIZATION); }
            return node;
        } catch (MetaGatewayException exception) {
            throw exception;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new MetaGatewayException(MetaGatewayException.Reason.UNAVAILABLE);
        } catch (IOException exception) {
            throw new MetaGatewayException(MetaGatewayException.Reason.UNAVAILABLE);
        } catch (RuntimeException exception) {
            throw invalid();
        }
    }

    private static Set<String> scopes(JsonNode permissions) {
        if (permissions == null || permissions.isNull()) { return Set.of(); }
        Set<String> result = new LinkedHashSet<>();
        if (permissions.isTextual()) {
            for (String scope : permissions.asText().split(",")) { addScope(result, scope.strip()); }
        } else if (permissions.isArray()) {
            for (JsonNode scope : permissions) {
                if (!scope.isTextual()) { throw invalid(); }
                addScope(result, scope.asText());
            }
        } else { throw invalid(); }
        return Set.copyOf(result);
    }

    private static void addScope(Set<String> target, String scope) {
        if (!scope.matches("instagram_[a-z0-9_]{1,100}")) { throw invalid(); }
        target.add(scope);
    }

    private static String token(JsonNode node) {
        String token = text(node, "access_token");
        validateToken(token);
        return token;
    }

    private static void validateToken(String token) {
        if (token == null || token.isBlank() || token.length() > 16384
                || !token.matches("[A-Za-z0-9._~+/-]+=*")) { throw invalid(); }
    }

    private static String text(JsonNode object, String name) {
        JsonNode value = object.get(name);
        if (value == null || (!value.isTextual() && !value.isIntegralNumber())) { return null; }
        return value.asText();
    }

    /** Official Instagram Login examples use data:[{...}]; accept exactly one identity, never guess. */
    private static JsonNode singleObject(JsonNode node) {
        if (!node.has("data")) { return node; }
        JsonNode data = node.get("data");
        if (!data.isArray() || data.size() != 1 || !data.get(0).isObject() || data.get(0).has("data")
                || node.has("access_token") || node.has("permissions") || node.has("user_id")
                || node.has("id") || node.has("username") || node.has("account_type")) { throw invalid(); }
        return data.get(0);
    }

    private void requireEnabled() {
        if (!settings.enabled()) { throw new MetaGatewayException(MetaGatewayException.Reason.UNAVAILABLE); }
    }

    private static boolean hasControl(String value) { return value.codePoints().anyMatch(Character::isISOControl); }
    private static MetaGatewayException invalid() { return new MetaGatewayException(MetaGatewayException.Reason.INVALID_RESPONSE); }

    private static String encode(Map<String, String> form) {
        return form.entrySet().stream().map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8)
                + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(java.util.stream.Collectors.joining("&"));
    }

    @FunctionalInterface
    interface Transport { RawResponse execute(HttpRequest request) throws IOException, InterruptedException; }
    record RawResponse(int status, byte[] body) { }

    static Transport defaultTransport() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        return request -> {
            // The Java 17 request timeout ends at the response headers. This deadline also covers
            // completion of our bounded body subscriber and cancels the HTTP exchange on timeout.
            HttpResponse<byte[]> response = completeWithin(
                    client.sendAsync(request, ignored -> new LimitedBodySubscriber()), Duration.ofSeconds(10));
            return new RawResponse(response.statusCode(), response.body());
        };
    }

    static <T> T completeWithin(CompletableFuture<T> response, Duration timeout) throws IOException, InterruptedException {
        try {
            return response.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | ExecutionException exception) {
            response.cancel(true);
            throw new IOException("Falha na comunicação com a Meta.");
        } catch (InterruptedException exception) {
            response.cancel(true);
            throw exception;
        }
    }

    private static final class LimitedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.Subscription subscription;

        @Override public CompletionStage<byte[]> getBody() { return body; }
        @Override public void onSubscribe(Flow.Subscription subscription) { this.subscription = subscription; subscription.request(1); }
        @Override public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > RESPONSE_LIMIT - bytes.size()) {
                    subscription.cancel();
                    body.completeExceptionally(invalid());
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable ignored) { body.completeExceptionally(invalid()); }
        @Override public void onComplete() { body.complete(bytes.toByteArray()); }
    }
}
