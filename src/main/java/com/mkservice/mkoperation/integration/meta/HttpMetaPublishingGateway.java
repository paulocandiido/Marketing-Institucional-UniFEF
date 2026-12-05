package com.mkservice.mkoperation.integration.meta;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Official Instagram Login publishing endpoints; uses the shared bounded, no-redirect transport. */
@Component
public final class HttpMetaPublishingGateway implements MetaPublishingGateway {
    private static final int RESPONSE_LIMIT = 65536;
    private final MetaSettings settings;
    private final HttpMetaGateway.Transport transport;
    private final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    public HttpMetaPublishingGateway(MetaSettings settings) { this(settings, HttpMetaGateway.defaultTransport()); }

    HttpMetaPublishingGateway(MetaSettings settings, HttpMetaGateway.Transport transport) {
        this.settings = settings;
        this.transport = transport;
    }

    @Override
    public String createImage(String accessToken, String instagramUserId, String publicImageUrl, String caption) {
        requireEnabled();
        id(instagramUserId);
        validateToken(accessToken);
        URI image = imageUri(publicImageUrl);
        String checkedCaption = MetaImageRequirements.caption(caption);
        JsonNode response = request(post(instagramUserId + "/media", accessToken,
                Map.of("image_url", image.toASCIIString(), "caption", checkedCaption)), false);
        return responseId(response, false);
    }

    @Override
    public String createReel(String token,String userId,String videoUrl,String caption){
        requireEnabled();id(userId);validateToken(token);
        return responseId(request(post(userId+"/media",token,Map.of("media_type","REELS",
                "video_url",imageUri(videoUrl).toASCIIString(),"caption",MetaImageRequirements.caption(caption),"share_to_feed",true)),false),false);
    }

    @Override
    public String createStory(String token, String userId, String imageUrl) {
        return createImageContainer(token,userId,imageUrl,Map.of("media_type","STORIES"));
    }

    @Override
    public String createCarouselItem(String token, String userId, String imageUrl) {
        return createImageContainer(token,userId,imageUrl,Map.of("is_carousel_item",true));
    }

    private String createImageContainer(String token,String userId,String imageUrl,Map<String,Object> extra) {
        requireEnabled();id(userId);validateToken(token);
        var payload=new java.util.HashMap<>(extra);
        payload.put("image_url",imageUri(imageUrl).toASCIIString());
        return responseId(request(post(userId+"/media",token,payload),false),false);
    }

    @Override
    public String createCarousel(String token,String userId,java.util.List<String> children,String caption) {
        requireEnabled();id(userId);validateToken(token);
        if(children==null||children.size()<2||children.size()>10||new java.util.HashSet<>(children).size()!=children.size()){
            throw failure(false);
        }
        children.forEach(HttpMetaPublishingGateway::id);
        return responseId(request(post(userId+"/media",token,Map.of("media_type","CAROUSEL",
                "children",String.join(",",children),"caption",MetaImageRequirements.caption(caption))),false),false);
    }

    @Override
    public ContainerState container(String accessToken, String creationId) {
        requireEnabled();
        id(creationId);
        validateToken(accessToken);
        JsonNode response = request(get(creationId + "?fields=status_code", accessToken), false);
        if (response.has("id") && !responseId(response, false).equals(creationId)) { throw failure(false); }
        String value = text(response, "status_code");
        try { return ContainerState.valueOf(value); }
        catch (IllegalArgumentException | NullPointerException exception) { throw failure(false); }
    }

    @Override
    public PublishedMedia publish(String accessToken, String instagramUserId, String creationId) {
        requireEnabled();
        id(instagramUserId);
        id(creationId);
        validateToken(accessToken);
        JsonNode response = request(post(instagramUserId + "/media_publish", accessToken,
                Map.of("creation_id", creationId)), true);
        return new PublishedMedia(responseId(response, true), null, null);
    }

    @Override
    public PublishedMedia receipt(String accessToken, String mediaId) {
        requireEnabled();
        id(mediaId);
        validateToken(accessToken);
        JsonNode response = request(get(mediaId + "?fields=id,permalink,username,caption,media_type,media_product_type,timestamp", accessToken), false);
        if (!responseId(response, false).equals(mediaId)) { throw failure(false); }
        return readMedia(response);
    }

    @Override
    public java.util.List<PublishedMedia> recent(String accessToken,String instagramUserId,boolean stories,java.time.Instant since){
        requireEnabled();id(instagramUserId);validateToken(accessToken);
        String edge=stories?"stories":"media";
        JsonNode response=request(get(instagramUserId+"/"+edge+"?fields=id,permalink,username,caption,media_type,media_product_type,timestamp&limit=25&since="+since.getEpochSecond(),accessToken),false);
        java.util.List<PublishedMedia> result=new java.util.ArrayList<>();
        JsonNode data=response.get("data");if(data==null||!data.isArray())throw failure(false);
        for(JsonNode node:data){if(result.size()>=25)break;result.add(readMedia(node));}
        return java.util.List.copyOf(result);
    }

    private static PublishedMedia readMedia(JsonNode response){
        String username = text(response, "username");
        if (username != null) {
            if (!username.matches("[A-Za-z0-9._]{1,100}")) { throw failure(false); }
            username = username.toLowerCase(Locale.ROOT);
        }
        java.time.Instant timestamp=null;String raw=text(response,"timestamp");
        if(raw!=null){try{timestamp=java.time.OffsetDateTime.parse(raw,java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ")).toInstant();}
            catch(java.time.DateTimeException ignored){try{timestamp=java.time.Instant.parse(raw);}catch(java.time.DateTimeException ignoredAgain){/* Missing evidence must not be invented. */}}}
        return new PublishedMedia(responseId(response,false), permalink(text(response, "permalink")), username,text(response,"caption"),text(response,"media_type"),text(response,"media_product_type"),timestamp);
    }

    private JsonNode request(HttpRequest.Builder builder, boolean publishing) {
        try {
            HttpRequest request = builder.timeout(Duration.ofSeconds(10)).header("Accept", "application/json").build();
            HttpMetaGateway.RawResponse response = transport.execute(request);
            if (response.status() == 401 || response.status() == 403) {
                throw new MetaPublishingException(MetaPublishingException.Reason.AUTHORIZATION);
            }
            if (response.status() == 429 || response.status() >= 500) { throw unavailable(publishing); }
            if (response.body() == null || response.body().length > RESPONSE_LIMIT) { throw failure(publishing); }
            JsonNode object = json.readTree(response.body());
            if (object == null || !object.isObject()) { throw failure(publishing); }
            if (object.has("error")) {
                JsonNode error = object.get("error");
                if (error.isObject() && error.has("code") && error.get("code").isIntegralNumber()) {
                    Integer code=numericCode(error,"code"),subcode=numericCode(error,"error_subcode");
                    throw new MetaPublishingException(code!=null&&java.util.Set.of(10,190,200).contains(code)
                            ? MetaPublishingException.Reason.AUTHORIZATION : MetaPublishingException.Reason.REJECTED,code,subcode);
                }
                throw failure(publishing);
            }
            if (response.status() < 200 || response.status() >= 300) { throw failure(publishing); }
            return object;
        } catch (MetaPublishingException exception) {
            throw exception;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw unavailable(publishing);
        } catch (IOException exception) {
            throw unavailable(publishing);
        } catch (RuntimeException exception) {
            throw failure(publishing);
        }
    }

    private HttpRequest.Builder post(String path, String token, Map<String, ?> payload) {
        String body;
        try { body = json.writeValueAsString(payload); }
        catch (RuntimeException exception) { throw failure(false); }
        return base(path, token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
    }

    private HttpRequest.Builder get(String path, String token) { return base(path, token).GET(); }

    private HttpRequest.Builder base(String path, String token) {
        return HttpRequest.newBuilder(URI.create("https://graph.instagram.com/" + settings.graphVersion() + "/" + path))
                .header("Authorization", "Bearer " + token);
    }

    private static String responseId(JsonNode response, boolean publishing) {
        String id = text(response, "id");
        if (id == null || !id.matches("[0-9]{1,100}")) { throw failure(publishing); }
        return id;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && (value.isTextual() || value.isIntegralNumber()) ? value.asText() : null;
    }
    private static Integer numericCode(JsonNode node,String field){
        JsonNode value=node.get(field);
        return value!=null&&value.isIntegralNumber()&&value.canConvertToInt()&&value.asInt()>=0?value.asInt():null;
    }

    private static void id(String value) {
        if (value == null || !value.matches("[0-9]{1,100}")) { throw failure(false); }
    }

    private static void validateToken(String value) {
        if (value == null || value.length() > 16384 || !value.matches("[A-Za-z0-9._~+/-]+=*")) { throw failure(false); }
    }

    private static URI imageUri(String value) {
        try {
            URI uri = URI.create(value);
            if (value.length() > 4096 || !"https".equals(uri.getScheme()) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getRawFragment() != null) { throw failure(false); }
            return uri;
        } catch (IllegalArgumentException | NullPointerException exception) { throw failure(false); }
    }

    private static String permalink(String value) {
        if (value == null || value.length() > 2048) { return null; }
        try {
            URI uri = URI.create(value);
            if (!"https".equals(uri.getScheme()) || uri.getRawUserInfo() != null || uri.getRawFragment() != null
                    || uri.getPort() != -1 && uri.getPort() != 443
                    || !("www.instagram.com".equalsIgnoreCase(uri.getHost()) || "instagram.com".equalsIgnoreCase(uri.getHost()))) { return null; }
            return uri.toASCIIString();
        } catch (IllegalArgumentException exception) { return null; }
    }

    private void requireEnabled() {
        if (!settings.enabled()) { throw new MetaPublishingException(MetaPublishingException.Reason.UNAVAILABLE); }
    }
    private static MetaPublishingException unavailable(boolean publishing) {
        return new MetaPublishingException(publishing ? MetaPublishingException.Reason.UNKNOWN_OUTCOME : MetaPublishingException.Reason.UNAVAILABLE);
    }
    private static MetaPublishingException failure(boolean publishing) {
        return new MetaPublishingException(publishing ? MetaPublishingException.Reason.UNKNOWN_OUTCOME : MetaPublishingException.Reason.REJECTED);
    }
}
