package com.mkservice.mkoperation.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MediaSanitizerTest {
    private final MediaSanitizer sanitizer = new MediaSanitizer();

    @Test
    void jpegIsNormalizedBeforePreviewApprovalAndRealPublicationWithoutChangingItsType() throws Exception {
        var image = sanitizer.sanitizeImage(upload("jpeg", 1080, 1080));
        assertEquals("image/jpeg", image.contentType());
        assertEquals(1080, ImageIO.read(new ByteArrayInputStream(image.data())).getWidth());
        sanitizer.validateRealPost(image.data(), image.contentType());
    }

    @Test
    void pngStaysAvailableForSimulationButCannotSilentlyBecomeARealJpegAfterApproval() throws Exception {
        var image = sanitizer.sanitizeImage(upload("png", 1080, 1080));
        assertEquals("image/png", image.contentType());
        assertThrows(ResponseStatusException.class, () -> sanitizer.validateRealPost(image.data(), image.contentType()));
    }

    @Test
    void realTestRejectsUnsupportedDimensionsAndAspectRatio() throws Exception {
        for (int[] size : new int[][]{{100,100},{1600,1600},{640,100},{640,1000}}) {
            var image = sanitizer.sanitizeImage(upload("jpeg", size[0], size[1]));
            assertThrows(ResponseStatusException.class, () -> sanitizer.validateRealPost(image.data(), image.contentType()));
        }
    }

    @Test
    void storyRequiresItsOwnVerticalJpegAndDoesNotReuseFeedAspectRatioRules() throws Exception {
        var vertical=media(360,640,0);
        MediaSanitizer.validateRealPublication("STORY",java.util.List.of(vertical));
        assertThrows(ResponseStatusException.class,()->MediaSanitizer.validateRealPublication("POST",java.util.List.of(vertical)));
        assertThrows(ResponseStatusException.class,()->MediaSanitizer.validateRealPublication("STORY",java.util.List.of(media(320,320,0))));
    }

    @Test
    void carouselRequiresTwoToTenImagesWithTheSameApprovedAspectRatio() throws Exception {
        var first=media(320,320,0);
        MediaSanitizer.validateRealPublication("CAROUSEL",java.util.List.of(first,media(640,640,1)));
        assertThrows(ResponseStatusException.class,()->MediaSanitizer.validateRealPublication("CAROUSEL",java.util.List.of(first)));
        assertThrows(ResponseStatusException.class,()->MediaSanitizer.validateRealPublication("CAROUSEL",java.util.Collections.nCopies(11,first)));
        assertThrows(ResponseStatusException.class,()->MediaSanitizer.validateRealPublication("CAROUSEL",java.util.List.of(first,media(400,500,1))));
    }

    private com.mkservice.mkoperation.repository.PublicationStore.Media media(int width,int height,int position) throws Exception {
        var image=sanitizer.sanitizeImage(upload("jpeg",width,height));
        return new com.mkservice.mkoperation.repository.PublicationStore.Media(java.util.UUID.randomUUID(),java.util.UUID.randomUUID(),1,position,image.contentType(),image.data(),"synthetic-digest");
    }

    @Test
    void malformedUploadsAreRejectedWithoutTrustingTheProvidedContentType() {
        assertThrows(ResponseStatusException.class, () -> sanitizer.sanitizeImage(
                new MockMultipartFile("files", "image.jpg", "image/jpeg", new byte[]{1,2,3,4})));
    }

    private MockMultipartFile upload(String format, int width, int height) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return new MockMultipartFile("files", "test." + format, "image/" + format, output.toByteArray());
    }
}
