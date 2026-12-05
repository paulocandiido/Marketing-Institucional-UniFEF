package com.mkservice.mkoperation.integration.meta;

/** Official image publishing operations. Container creation never counts as a published receipt. */
public interface MetaPublishingGateway {
    String createImage(String accessToken, String instagramUserId, String publicImageUrl, String caption);
    String createReel(String accessToken, String instagramUserId, String publicVideoUrl, String caption);
    String createStory(String accessToken, String instagramUserId, String publicImageUrl);
    String createCarouselItem(String accessToken, String instagramUserId, String publicImageUrl);
    String createCarousel(String accessToken, String instagramUserId, java.util.List<String> children, String caption);
    ContainerState container(String accessToken, String creationId);
    PublishedMedia publish(String accessToken, String instagramUserId, String creationId);
    PublishedMedia receipt(String accessToken, String mediaId);
    java.util.List<PublishedMedia> recent(String accessToken,String instagramUserId,boolean stories,java.time.Instant since);

    enum ContainerState { IN_PROGRESS, FINISHED, PUBLISHED, ERROR, EXPIRED }
    record PublishedMedia(String mediaId, String permalink, String username,String caption,String mediaType,String productType,java.time.Instant timestamp) {
        public PublishedMedia(String mediaId,String permalink,String username){this(mediaId,permalink,username,null,null,null,null);}
    }
}
