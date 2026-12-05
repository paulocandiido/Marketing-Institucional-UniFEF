package com.mkservice.mkoperation.service;

import java.awt.image.BufferedImage;
import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Component
public class MediaSanitizer {
    private final java.util.concurrent.Semaphore preparation=new java.util.concurrent.Semaphore(1);
    private void acquire(){if(!preparation.tryAcquire())throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Há imagens sendo preparadas. Tente novamente em instantes.");}
    public record SanitizedImage(byte[] data, String contentType) { }

    public byte[] sanitize(MultipartFile file) {
        return sanitizeImage(file).data();
    }

    public SanitizedImage sanitizeImage(MultipartFile file) {
        if (file.isEmpty() || file.getSize()>8*1024*1024) { throw invalid(); }
        acquire();
        try {
                var source=PublicationImagePreparer.read(file.getBytes());
                BufferedImage image=source.image();
                var output=new ByteArrayOutputStream();
                boolean jpeg=source.jpeg();
                if (jpeg) {
                    BufferedImage rgb=new BufferedImage(image.getWidth(),image.getHeight(),BufferedImage.TYPE_INT_RGB);
                    var graphics=rgb.createGraphics();
                    try { graphics.setColor(Color.WHITE);graphics.fillRect(0,0,rgb.getWidth(),rgb.getHeight());graphics.drawImage(image,0,0,null); }
                    finally { graphics.dispose(); }
                    if (!ImageIO.write(rgb,"jpeg",output)) { throw invalid(); }
                } else if (!ImageIO.write(image,"png",output)) { throw invalid(); }
                if (output.size()>12*1024*1024) { throw invalid(); }
                return new SanitizedImage(output.toByteArray(),jpeg?"image/jpeg":"image/png");
        } catch (ResponseStatusException exception) { throw exception; }
        catch (Exception exception) { throw invalid(); }
        finally { preparation.release(); }
    }
    public java.util.List<com.mkservice.mkoperation.repository.PublicationStore.Media> prepareForInstagram(
            String format,java.util.List<com.mkservice.mkoperation.repository.PublicationStore.Media> media) {
        acquire();
        try{return PublicationImagePreparer.prepare(format,media);}finally{preparation.release();}
    }
    public static void validateRealPost(byte[] data, String contentType) {
        validateRealImage(data,contentType,false);
    }
    public static void validateRealPublication(String format,java.util.List<com.mkservice.mkoperation.repository.PublicationStore.Media> media) {
        if("REEL".equals(format)){
            if(media.size()!=1||!"video/mp4".equals(media.get(0).contentType())||media.get(0).data()==null
                    ||media.get(0).data().length==0||media.get(0).data().length>VideoSanitizer.MAX_PREPARED_BYTES){throw realInvalid();}
            // MP4 bytes were inspected and normalized on upload; approval binds their digest.
            return;
        }
        if(!java.util.Set.of("POST","STORY","CAROUSEL").contains(format)
                || (format.equals("CAROUSEL")?(media.size()<2||media.size()>10):media.size()!=1)){
            throw realInvalid();
        }
        int[] first=null;
        for(var item:media){
            int[] size=validateRealImage(item.data(),item.contentType(),format.equals("STORY"));
            if(first!=null&&(long)first[0]*size[1]!=(long)size[0]*first[1]){
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Use imagens de carrossel com a mesma proporção para preservar o enquadramento aprovado.");
            }
            first=size;
        }
    }
    private static int[] validateRealImage(byte[] data,String contentType,boolean story) {
        if (!"image/jpeg".equals(contentType) || data == null || data.length == 0 || data.length > 8_000_000) { throw realInvalid(); }
        try (var input=ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            var readers=ImageIO.getImageReaders(input);
            if (!readers.hasNext()) { throw realInvalid(); }
            var reader=readers.next();
            try {
                reader.setInput(input);
                int width=reader.getWidth(0),height=reader.getHeight(0);
                if(!reader.getFormatName().equalsIgnoreCase("JPEG")){throw realInvalid();}
                if(story){com.mkservice.mkoperation.integration.meta.MetaImageRequirements.validateStory(width,height,data.length,contentType);}
                else{com.mkservice.mkoperation.integration.meta.MetaImageRequirements.validate(width,height,data.length,contentType);}
                return new int[]{width,height};
            } finally { reader.dispose(); }
        } catch (ResponseStatusException exception) { throw exception; }
        catch (Exception exception) { throw realInvalid(); }
    }
    private static ResponseStatusException realInvalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST,
            "Use JPEG de até 8 MB por imagem e largura entre 320 e 1440 pixels. Post/carrossel: proporção de 4:5 a 1,91:1. Story: vertical 9:16."); }
    private ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST,
            "Use imagens PNG ou JPEG de até 8 MB e 40 milhões de pixels."); }
}
