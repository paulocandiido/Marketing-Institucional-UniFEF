package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.repository.PublicationStore.Media;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Prepares the actual reviewed bytes, never alters approved media during sending. */
final class PublicationImagePreparer {
    record Source(BufferedImage image, boolean jpeg, boolean transformed) { }
    record Frame(int width, int height) { }

    static Source read(byte[] bytes) throws Exception {
        try (var input=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers=ImageIO.getImageReaders(input);
            if (!readers.hasNext()) { throw invalid(); }
            var reader=readers.next();
            try {
                reader.setInput(input);
                String format=reader.getFormatName();
                int width=reader.getWidth(0),height=reader.getHeight(0);
                if (!(format.equalsIgnoreCase("PNG")||format.equalsIgnoreCase("JPEG")) || width<1 || height<1
                        || width>32768 || height>32768 || (long)width*height>40_000_000) { throw invalid(); }
                var parameters=reader.getDefaultReadParam();
                int sample=Math.max(1,(Math.max(width,height)+2879)/2880);
                parameters.setSourceSubsampling(sample,sample,0,0);
                BufferedImage image=reader.read(0,parameters);
                int orientation=ImageOrientation.read(bytes);
                return new Source(ImageOrientation.apply(image,orientation),format.equalsIgnoreCase("JPEG"),sample>1||orientation!=1);
            } finally { reader.dispose(); }
        }
    }

    static List<Media> prepare(String format,List<Media> media) {
        if (media.isEmpty() || "REEL".equals(format)) { return media; }
        try {
            var first=read(media.get(0).data()).image();
            Frame frame=frame(first.getWidth(),first.getHeight(),"STORY".equals(format));
            List<Media> result=new ArrayList<>();
            for (var item:media) {
                var source=read(item.data());
                var image=source.image();
                byte[] bytes=item.data();
                if (!source.jpeg() || source.transformed() || image.getWidth()!=frame.width() || image.getHeight()!=frame.height()) {
                    var canvas=new BufferedImage(frame.width(),frame.height(),BufferedImage.TYPE_INT_RGB);
                    var graphics=canvas.createGraphics();
                    try {
                        graphics.setColor(Color.WHITE);graphics.fillRect(0,0,frame.width(),frame.height());
                        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                        graphics.setRenderingHint(RenderingHints.KEY_RENDERING,RenderingHints.VALUE_RENDER_QUALITY);
                        double scale=Math.min((double)frame.width()/image.getWidth(),(double)frame.height()/image.getHeight());
                        int width=Math.min(frame.width(),Math.max(1,(int)Math.round(image.getWidth()*scale)));
                        int height=Math.min(frame.height(),Math.max(1,(int)Math.round(image.getHeight()*scale)));
                        graphics.drawImage(image,(frame.width()-width)/2,(frame.height()-height)/2,width,height,null);
                    } finally { graphics.dispose(); }
                    bytes=jpeg(canvas);
                }
                if (bytes.length>8_000_000) { throw invalid(); }
                String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                result.add(new Media(item.id(),item.publicationId(),item.revision(),item.position(),"image/jpeg",bytes,digest));
            }
            MediaSanitizer.validateRealPublication(format,result);
            return List.copyOf(result);
        } catch (ResponseStatusException exception) { throw exception; }
        catch (Exception exception) { throw invalid(); }
    }

    static Frame frame(int width,int height,boolean story) {
        if (story) { return new Frame(1080,1920); }
        int targetWidth=Math.max(320,Math.min(1440,width));
        double ratio=Math.max(0.8,Math.min(1.91,(double)width/height));
        int targetHeight=(int)Math.round(targetWidth/ratio);
        targetHeight=Math.max((int)Math.ceil(100.0*targetWidth/191),Math.min(5*targetWidth/4,targetHeight));
        return new Frame(targetWidth,targetHeight);
    }

    private static byte[] jpeg(BufferedImage image) throws Exception {
        var writer=ImageIO.getImageWritersByFormatName("jpeg").next();
        try (var bytes=new ByteArrayOutputStream();var output=ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(output);
            var parameters=writer.getDefaultWriteParam();
            parameters.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);parameters.setCompressionQuality(0.92f);
            writer.write(null,new javax.imageio.IIOImage(image,null,null),parameters);output.flush();
            return bytes.toByteArray();
        } finally { writer.dispose(); }
    }

    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST,
            "Não foi possível preparar esta imagem. Use PNG ou JPEG íntegro, de até 8 MB e 40 milhões de pixels."); }
}
