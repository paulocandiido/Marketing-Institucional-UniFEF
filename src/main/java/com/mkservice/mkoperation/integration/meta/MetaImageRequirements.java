package com.mkservice.mkoperation.integration.meta;

import java.util.regex.Pattern;

/** Conservative local validation against Meta's JPEG feed-image reference. */
public final class MetaImageRequirements {
    // The reference says 8 MB; a decimal bound is intentionally safe for either interpretation.
    public static final int MAX_BYTES = 8_000_000;
    private static final Pattern HASHTAG = Pattern.compile("#[\\p{L}\\p{N}_]+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern MENTION = Pattern.compile("@[a-zA-Z0-9._]+");

    private MetaImageRequirements() { }

    public static void validate(int width, int height, int bytes, String contentType) {
        if (!"image/jpeg".equals(contentType) || bytes <= 0 || bytes > MAX_BYTES || width < 320 || width > 1440
                || height <= 0 || 5L * width < 4L * height || 100L * width > 191L * height) {
            throw new MetaPublishingException(MetaPublishingException.Reason.REJECTED);
        }
    }

    public static String caption(String caption) {
        String value = caption == null ? "" : caption;
        if (value.codePointCount(0, value.length()) > 2200 || HASHTAG.matcher(value).results().limit(31).count() > 30
                || MENTION.matcher(value).results().limit(21).count() > 20) {
            throw new MetaPublishingException(MetaPublishingException.Reason.REJECTED);
        }
        return value;
    }

    /** Product restriction: vertical 9:16 avoids implicit Story cropping after approval. */
    public static void validateStory(int width,int height,int bytes,String contentType) {
        if(!"image/jpeg".equals(contentType)||bytes<=0||bytes>MAX_BYTES||width<320||width>1440
                ||height<=0||16L*width!=9L*height){
            throw new MetaPublishingException(MetaPublishingException.Reason.REJECTED);
        }
    }
}
