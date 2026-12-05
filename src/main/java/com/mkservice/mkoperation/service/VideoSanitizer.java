package com.mkservice.mkoperation.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Bounded preparation BEFORE the saved preview, approval and fingerprinting. */
@Component
public class VideoSanitizer {
    public static final long MAX_UPLOAD_BYTES=1_000_000_000L;
    // Persist only the prepared clip. The larger camera original stays on disk.
    public static final int MAX_PREPARED_BYTES=50*1024*1024;
    private final Path directory;
    private final Semaphore slots=new Semaphore(2);
    private final JsonMapper json=JsonMapper.builder().build();
    public VideoSanitizer(@Value("${mkoperation.video.tools-directory:.local/video-tools/bin}") String directory){
        this.directory=Path.of(directory).toAbsolutePath().normalize();
    }
    public byte[] sanitize(MultipartFile upload){
        if(upload.isEmpty()||upload.getSize()<16||upload.getSize()>MAX_UPLOAD_BYTES){throw invalid();}
        if(!slots.tryAcquire()){throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Há vídeos sendo conferidos. Aguarde e tente novamente.");}
        Path input=null,output=null,report=null;
        try{
            requireTools();
            input=Files.createTempFile("mkop-video-",".mp4");output=Files.createTempFile("mkop-video-clean-",".mp4");
            report=Files.createTempFile("mkop-video-probe-",".json");
            long requiredSpace=upload.getSize()+MAX_PREPARED_BYTES+128L*1024*1024;
            if(Files.getFileStore(input).getUsableSpace()<requiredSpace){
                throw new ResponseStatusException(HttpStatus.INSUFFICIENT_STORAGE,"O servidor está sem espaço temporário suficiente para preparar este vídeo. Procure a Direção.");
            }
            String demuxer=copyUpload(upload,input);
            run("ffprobe",List.of("-v","error","-protocol_whitelist","file,pipe","-f",demuxer,"-show_streams","-show_format","-of","json",input.toString()),report,Duration.ofSeconds(15));
            if(Files.size(report)>65536){throw invalid();}
            var information=json.readTree(Files.readAllBytes(report));
            var plan=conversionPlan(information);
            boolean compatible;
            try { validate(information);compatible=true; } catch(ResponseStatusException exception) { compatible=false; }
            if(compatible&&Files.size(input)<=MAX_PREPARED_BYTES) {
                // Decode every frame; a compatible header alone does not prove integrity.
                run("ffmpeg",List.of("-nostdin","-v","error","-xerror","-threads","2","-protocol_whitelist","file,pipe","-f",demuxer,"-i",input.toString(),
                    "-map","0:v:0","-map","0:a:0?","-f","null","-"),null,Duration.ofSeconds(60));
                run("ffmpeg",List.of("-nostdin","-v","error","-y","-protocol_whitelist","file,pipe","-f",demuxer,"-i",input.toString(),
                    "-map","0:v:0","-map","0:a:0?","-c","copy","-map_metadata","-1","-map_metadata:s","-1","-map_chapters","-1","-movflags","+faststart",output.toString()),null,Duration.ofSeconds(20));
            } else {
                // Autorotation applies the camera's display orientation, never a forced portrait crop.
                // The whole clip is decoded with errors fatal; no duration trimming or network inputs.
                run("ffmpeg",List.of("-nostdin","-v","error","-xerror","-y","-threads","2","-filter_threads","1",
                    "-protocol_whitelist","file,pipe","-f",demuxer,"-i",input.toString(),"-map","0:v:0","-map","0:a:0?",
                    "-vf","scale="+plan.width()+":"+plan.height()+":flags=lanczos:out_range=tv,setsar=1,fps="+plan.rate(),
                    "-c:v","libx264","-preset","veryfast","-crf","21","-maxrate","4M","-bufsize","8M","-pix_fmt","yuv420p","-color_range","tv","-threads","2",
                    "-c:a","aac","-ar","48000","-ac","2","-b:a","112k",
                    "-map_metadata","-1","-map_metadata:s","-1","-map_chapters","-1","-metadata:s:v:0","rotate=0","-movflags","+faststart",output.toString()),null,Duration.ofSeconds(180));
            }
            if(Files.size(output)==0||Files.size(output)>MAX_PREPARED_BYTES){throw invalid();}
            run("ffprobe",List.of("-v","error","-protocol_whitelist","file,pipe","-f","mov","-show_streams","-show_format","-of","json",output.toString()),report,Duration.ofSeconds(15));
            if(Files.size(report)>65536){throw invalid();}
            validate(json.readTree(Files.readAllBytes(report)));
            return Files.readAllBytes(output);
        }catch(ResponseStatusException exception){throw exception;}
        catch(InterruptedException exception){Thread.currentThread().interrupt();throw invalid();}
        catch(Exception exception){throw invalid();}
        finally{for(Path file:new Path[]{input,output,report}){if(file!=null){try{Files.deleteIfExists(file);}catch(java.io.IOException ignored){}}}slots.release();}
    }
    private static String copyUpload(MultipartFile upload,Path target)throws java.io.IOException{
        try(var source=upload.getInputStream();var destination=Files.newOutputStream(target)){
            // Inspect the signature before copying; never allocate a byte array for the original.
            byte[] header=source.readNBytes(16);
            String demuxer=inputDemuxer(header);
            destination.write(header);long count=header.length;
            byte[] buffer=new byte[64*1024];int read;
            while((read=source.read(buffer))!=-1){
                count+=read;if(count>MAX_UPLOAD_BYTES||count>upload.getSize()){throw invalid();}
                destination.write(buffer,0,read);
            }
            if(count!=upload.getSize()){throw invalid();}
            return demuxer;
        }
    }
    static String inputDemuxer(byte[] header){
        if(header.length!=16)throw invalid();
        String atom=new String(header,4,4,java.nio.charset.StandardCharsets.US_ASCII);
        // Select a bounded demuxer by actual bytes, never by MIME, filename or automatic probing.
        if("ftyp".equals(atom)||Set.of("moov","mdat","wide").contains(atom))return "mov";
        if(new String(header,0,4,java.nio.charset.StandardCharsets.US_ASCII).equals("RIFF")
                &&new String(header,8,4,java.nio.charset.StandardCharsets.US_ASCII).equals("AVI "))return "avi";
        if((header[0]&255)==0x1a&&(header[1]&255)==0x45&&(header[2]&255)==0xdf&&(header[3]&255)==0xa3)return "matroska";
        if(java.util.Arrays.equals(header,java.util.HexFormat.of().parseHex("3026b2758e66cf11a6d900aa0062ce6c")))return "asf";
        throw invalid();
    }
    record ConversionPlan(int width,int height,int rate) { }
    ConversionPlan conversionPlan(JsonNode root) {
        double duration=root.path("format").path("duration").asDouble(0);
        if(!Double.isFinite(duration)||duration<3||duration>90){throw invalid();}
        JsonNode video=null;int audios=0;
        for(var stream:root.path("streams")){
            if("video".equals(stream.path("codec_type").asText())){
                if(video!=null||!Set.of("h264","hevc","mpeg4","vp8","vp9","av1","mjpeg","prores","wmv1","wmv2","wmv3","vc1").contains(stream.path("codec_name").asText())){throw invalid();}
                video=stream;
            }else if("audio".equals(stream.path("codec_type").asText())){
                if(++audios>1||!Set.of("aac","mp3","alac","pcm_s16le","pcm_s24le","pcm_s32le","pcm_f32le","opus","vorbis","flac","ac3","eac3","wmav1","wmav2","wmapro").contains(stream.path("codec_name").asText())
                        ||stream.path("channels").asInt()<1||stream.path("channels").asInt()>8){throw invalid();}
            }else{throw invalid();}
        }
        if(video==null){throw invalid();}
        int width=video.path("width").asInt(),height=video.path("height").asInt();
        double rate=fraction(video.path("avg_frame_rate").asText());
        String sar=video.path("sample_aspect_ratio").asText("1:1");
        if(width<64||height<64||width>4096||height>4096||(long)width*height>16_000_000
                ||rate<1||rate>120||!Set.of("1:1","0:1","N/A").contains(sar)){throw invalid();}
        double rotation=0;
        if(video.path("tags").has("rotate")){rotation=video.path("tags").path("rotate").asDouble(Double.NaN);}
        for(var side:video.path("side_data_list")){if(side.has("rotation")){rotation=side.path("rotation").asDouble(Double.NaN);}}
        if(!Double.isFinite(rotation)||rotation%90!=0){throw invalid();}
        if(Math.abs(rotation%180)==90){int temporary=width;width=height;height=temporary;}
        if((long)width*16<(long)height*9||(long)width*9>(long)height*16){throw invalid();}
        double scale=Math.min(1.0,1920.0/Math.max(width,height));
        scale=Math.max(scale,320.0/Math.min(width,height));
        int targetWidth=(int)Math.round(width*scale/2)*2,targetHeight=(int)Math.round(height*scale/2)*2;
        // Round inward at the API's portrait/landscape boundaries.
        while(16L*targetWidth<9L*targetHeight){targetHeight-=2;}
        while(9L*targetWidth>16L*targetHeight){targetWidth-=2;}
        if(targetWidth<320||targetHeight<320||targetWidth>1920||targetHeight>1920){throw invalid();}
        return new ConversionPlan(targetWidth,targetHeight,rate>=23&&rate<=60?(int)Math.round(rate):30);
    }
    private void requireTools(){
        if(!Files.isRegularFile(executable("ffprobe"))||!Files.isRegularFile(executable("ffmpeg"))){
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"A validação de vídeo ainda não está disponível neste servidor. Solicite à Direção a preparação desse recurso.");
        }
    }
    private Path executable(String name){return directory.resolve(name+(System.getProperty("os.name").startsWith("Windows")?".exe":""));}
    private void run(String tool,List<String> arguments,Path report,Duration timeout)throws Exception{
        var command=new ArrayList<String>();command.add(executable(tool).toString());command.addAll(arguments);
        var builder=new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.redirectOutput(report==null?ProcessBuilder.Redirect.DISCARD:ProcessBuilder.Redirect.to(report.toFile()));
        Process process=builder.start();process.getOutputStream().close();
        try{if(!process.waitFor(timeout.toMillis(),TimeUnit.MILLISECONDS)||process.exitValue()!=0){throw invalid();}}
        finally{if(process.isAlive()){process.destroyForcibly();process.waitFor(5,TimeUnit.SECONDS);}}
    }
    void validate(JsonNode root){
        var streams=root.path("streams");int videos=0,audios=0;
        double duration=root.path("format").path("duration").asDouble(0);
        if(!Double.isFinite(duration)||duration<3||duration>90){throw invalid();}
        for(var stream:streams){
            String type=stream.path("codec_type").asText();
            if(type.equals("video")){
                videos++;int width=stream.path("width").asInt(),height=stream.path("height").asInt();
                double rate=fraction(stream.path("avg_frame_rate").asText());
                if(!stream.path("codec_name").asText().equals("h264")||!stream.path("pix_fmt").asText().equals("yuv420p")
                        ||width<320||width>1920||height<320||height>1920
                        ||(long)width*16<(long)height*9||(long)width*9>(long)height*16
                        ||width%2!=0||height%2!=0||rate<23||rate>60||stream.path("bit_rate").asLong(0)>25_000_000){throw invalid();}
                if(stream.path("tags").has("rotate")&&!stream.path("tags").path("rotate").asText().equals("0")){throw invalid();}
                for(var side:stream.path("side_data_list")){if(side.path("rotation").asDouble(0)!=0){throw invalid();}}
                double length=stream.path("duration").asDouble(duration);
                if(!Double.isFinite(length)||length<3||length>90){throw invalid();}
            }else if(type.equals("audio")){
                audios++;
                if(!stream.path("codec_name").asText().equals("aac")||stream.path("sample_rate").asInt()!=48000
                        ||stream.path("channels").asInt()<1||stream.path("channels").asInt()>2||stream.path("bit_rate").asLong(0)>128_000){throw invalid();}
            }else{throw invalid();}
        }
        if(videos!=1||audios>1||root.path("format").path("bit_rate").asLong(0)>25_128_000){throw invalid();}
    }
    private static double fraction(String value){try{String[] parts=value.split("/");double result=Double.parseDouble(parts[0])/(parts.length==2?Double.parseDouble(parts[1]):1);return Double.isFinite(result)?result:0;}catch(RuntimeException exception){return 0;}}
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,
            "Não foi possível preparar o vídeo. Envie MP4, MOV, M4V, AVI, MKV, WebM ou WMV íntegro, até 1 GB e 3 a 90 segundos, horizontal, vertical ou quadrado (entre 9:16 e 16:9), até 4096 pixels por lado. O sistema converte para o formato de publicação ao salvar, sem recortar ou reduzir a duração.");}
}
