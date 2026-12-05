package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.repository.PublicationStore.Media;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import static org.junit.jupiter.api.Assertions.*;

class PublicationImagePreparerTest {
    @Test void pngTransparencyBecomesWhiteJpegBeforeReview() throws Exception {
        var transparent=new BufferedImage(640,640,BufferedImage.TYPE_INT_ARGB);
        var graphics=transparent.createGraphics();graphics.setColor(Color.RED);graphics.fillRect(200,200,240,240);graphics.dispose();
        var prepared=PublicationImagePreparer.prepare("POST",List.of(media(transparent,"png",0)));
        var image=read(prepared.get(0));
        assertEquals("image/jpeg",prepared.get(0).contentType());
        assertTrue(new Color(image.getRGB(10,10)).getRed()>245);
        assertTrue(new Color(image.getRGB(320,320)).getGreen()<20);
        assertEquals(digest(prepared.get(0).data()),prepared.get(0).digest());
    }
    @Test void portraitAndPanoramaAreFittedWithoutRemovingTheirEdges() throws Exception {
        for(int[] size:new int[][]{{600,1200},{1600,500},{80,80},{2000,2000}}){
            var source=solid(size[0],size[1],Color.RED);
            var result=PublicationImagePreparer.prepare("POST",List.of(media(source,"png",0)));
            var frame=read(result.get(0));
            MediaSanitizer.validateRealPublication("POST",result);
            assertTrue(frame.getWidth()>=320&&frame.getWidth()<=1440);
            assertTrue(new Color(frame.getRGB(frame.getWidth()/2,frame.getHeight()/2)).getRed()>240);
            // Padding, rather than a crop, preserves the entire narrower/taller source.
            if(size[0]==600)assertTrue(new Color(frame.getRGB(5,frame.getHeight()/2)).getGreen()>240);
            if(size[0]==1600)assertTrue(new Color(frame.getRGB(frame.getWidth()/2,5)).getGreen()>240);
        }
    }
    @Test void mixedCarouselUsesFirstImageFrameAndKeepsOrderAndContent() throws Exception {
        var inputs=List.of(media(solid(400,500,Color.RED),"png",0),media(solid(1200,600,Color.BLUE),"jpeg",1));
        var result=PublicationImagePreparer.prepare("CAROUSEL",inputs);
        MediaSanitizer.validateRealPublication("CAROUSEL",result);
        for(int i=0;i<2;i++){
            var image=read(result.get(i));assertEquals(400,image.getWidth());assertEquals(500,image.getHeight());
            assertEquals(inputs.get(i).id(),result.get(i).id());assertEquals(i,result.get(i).position());
        }
        assertTrue(new Color(read(result.get(1)).getRGB(200,10)).getRed()>240);
        assertTrue(new Color(read(result.get(1)).getRGB(200,250)).getBlue()>240);
    }
    @Test void storyFitsWholeLandscapeIntoItsVerticalFrame() throws Exception {
        var result=PublicationImagePreparer.prepare("STORY",List.of(media(solid(1200,600,Color.BLUE),"png",0)));
        MediaSanitizer.validateRealPublication("STORY",result);
        var image=read(result.get(0));assertEquals(1080,image.getWidth());assertEquals(1920,image.getHeight());
        assertTrue(new Color(image.getRGB(540,10)).getRed()>240);
        assertTrue(new Color(image.getRGB(540,960)).getBlue()>240);
    }
    @Test void preparingAnAlreadyPreparedVersionDoesNotReencodeIt() throws Exception {
        var first=PublicationImagePreparer.prepare("POST",List.of(media(solid(1600,800,Color.RED),"png",0)));
        var second=PublicationImagePreparer.prepare("POST",first);
        assertArrayEquals(first.get(0).data(),second.get(0).data());assertEquals(first.get(0).digest(),second.get(0).digest());
    }
    @Test void existingCompatibleJpegIsPreservedExactly() throws Exception {
        var source=media(solid(1080,1350,Color.BLUE),"jpeg",0);
        assertArrayEquals(source.data(),PublicationImagePreparer.prepare("POST",List.of(source)).get(0).data());
    }
    @Test void cameraPhotoIsReadWithBoundedSubsampling() throws Exception {
        var bytes=media(solid(4032,3024,Color.RED),"jpeg",0).data();
        var sanitized=new MediaSanitizer().sanitizeImage(new MockMultipartFile("files","phone.jpg","image/jpeg",bytes));
        var image=ImageIO.read(new ByteArrayInputStream(sanitized.data()));
        assertTrue(image.getWidth()<=2880&&image.getHeight()<=2880);
    }
    @Test void subsampledJpegMustNotReuseItsOversizedEncodedOriginal() throws Exception {
        var source=media(solid(2880,2881,Color.BLUE),"jpeg",0);
        var prepared=PublicationImagePreparer.prepare("POST",List.of(source));
        var image=read(prepared.get(0));
        assertEquals(1440,image.getWidth());assertEquals(1441,image.getHeight());
        MediaSanitizer.validateRealPublication("POST",prepared);
    }
    @Test void exifIsAppliedBeforeMetadataIsStripped() throws Exception {
        var source=media(solid(640,360,Color.RED),"jpeg",0).data();
        var exif=exif(6);var bytes=new ByteArrayOutputStream();bytes.write(source,0,2);bytes.write(exif);bytes.write(source,2,source.length-2);
        var prepared=new MediaSanitizer().sanitizeImage(new MockMultipartFile("files","camera.jpg","image/jpeg",bytes.toByteArray()));
        var image=ImageIO.read(new ByteArrayInputStream(prepared.data()));
        assertEquals(360,image.getWidth());assertEquals(640,image.getHeight());assertEquals(1,ImageOrientation.read(prepared.data()));
    }
    @Test void allExifTransformsPreserveEveryPixelAndHaveCorrectDimensions() {
        var source=new BufferedImage(3,2,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<2;y++)for(int x=0;x<3;x++)source.setRGB(x,y,new Color(30+x*50,50+y*100,0).getRGB());
        for(int orientation=1;orientation<=8;orientation++){
            var image=ImageOrientation.apply(source,orientation);
            assertEquals(orientation>=5?2:3,image.getWidth());assertEquals(orientation>=5?3:2,image.getHeight());
            var colors=new java.util.HashSet<Integer>();for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)colors.add(image.getRGB(x,y));
            assertEquals(6,colors.size());
        }
        assertEquals(source.getRGB(0,0),ImageOrientation.apply(source,6).getRGB(1,0));
    }
    @Test void malformedExifAndImagesCannotBypassValidation() {
        assertEquals(1,ImageOrientation.read(new byte[]{(byte)255,(byte)216,(byte)255,(byte)225,0,100}));
        var bad=new Media(UUID.randomUUID(),UUID.randomUUID(),1,0,"image/png",new byte[]{1,2,3},"bad");
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->PublicationImagePreparer.prepare("POST",List.of(bad)));
    }
    @Test void videoAndEmptyDraftAreNotConvertedToImages() {
        var video=new Media(UUID.randomUUID(),UUID.randomUUID(),1,0,"video/mp4",new byte[]{1},"video");
        assertEquals(List.of(video),PublicationImagePreparer.prepare("REEL",List.of(video)));
        assertEquals(List.of(),PublicationImagePreparer.prepare("POST",List.of()));
    }
    private static byte[] exif(int orientation){
        return new byte[]{(byte)255,(byte)225,0,34,'E','x','i','f',0,0,'I','I',42,0,8,0,0,0,1,0,0x12,1,3,0,1,0,0,0,(byte)orientation,0,0,0,0,0,0,0};
    }
    private static BufferedImage solid(int width,int height,Color color){var image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();g.setColor(color);g.fillRect(0,0,width,height);g.dispose();return image;}
    private static Media media(BufferedImage image,String format,int position)throws Exception{var bytes=new ByteArrayOutputStream();ImageIO.write(image,format,bytes);return new Media(UUID.randomUUID(),UUID.randomUUID(),1,position,"image/"+(format.equals("jpeg")?"jpeg":"png"),bytes.toByteArray(),digest(bytes.toByteArray()));}
    private static BufferedImage read(Media media)throws Exception{return ImageIO.read(new ByteArrayInputStream(media.data()));}
    private static String digest(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}
