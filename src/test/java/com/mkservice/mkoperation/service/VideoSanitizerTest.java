package com.mkservice.mkoperation.service;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class VideoSanitizerTest {
    private final VideoSanitizer videos=new VideoSanitizer(System.getenv().getOrDefault("MKOP_VIDEO_TOOLS_DIRECTORY",".local/video-tools/bin"));
    private final JsonMapper json=JsonMapper.builder().build();
    private static final String VALID="""
        {"format":{"duration":"3.2","bit_rate":"900000"},"streams":[{"codec_type":"video","codec_name":"h264",
        "pix_fmt":"yuv420p","width":360,"height":640,"avg_frame_rate":"30/1","duration":"3.2","bit_rate":"890000"}]}
        """;
    @Test void verifiesAllFramesAndStripsMetadataWithoutTrustingClientMime()throws Exception{
        byte[] source=fixture();
        byte[] clean=videos.sanitize(new MockMultipartFile("files","untrusted.png","image/png",source));
        assertTrue(clean.length>0);
        assertFalse(new String(clean,StandardCharsets.ISO_8859_1).contains("synthetic-mkop-fixture"));
        assertTrue(new String(source,StandardCharsets.ISO_8859_1).contains("synthetic-mkop-fixture"));
        assertDoesNotThrow(()->videos.sanitize(new MockMultipartFile("files","video.mp4","video/mp4",clean)));
    }
    @Test void refusesSpoofedAndTruncatedMp4Files()throws Exception{
        for(byte[] data:new byte[][]{"#EXTM3U\nhttps://example.invalid/media".getBytes(),new byte[0],Arrays.copyOf(fixture(),fixture().length/2)}){
            assertThrows(ResponseStatusException.class,()->videos.sanitize(new MockMultipartFile("files","test.mp4","video/mp4",data)));
        }
    }
    @Test void missingToolsFailClosedWithClearMessage()throws Exception{
        var error=assertThrows(ResponseStatusException.class,()->new VideoSanitizer("target/no-video-tools-here").sanitize(new MockMultipartFile("files",fixture())));
        assertEquals(503,error.getStatusCode().value());
    }
    @Test void sizeLimitIsAppliedBeforeRunningTools(){
        var upload=new MockMultipartFile("files",new byte[1]){
            @Override public long getSize(){return VideoSanitizer.MAX_UPLOAD_BYTES+1L;}
            @Override public java.io.InputStream getInputStream(){throw new AssertionError("Oversized source must not be read");}
        };
        assertThrows(ResponseStatusException.class,()->videos.sanitize(upload));
    }
    @Test void acceptsLargeCameraOriginalWithoutLoadingItIntoHeap()throws Exception{
        byte[] clip=generate(java.util.List.of("-f","lavfi","-i","color=c=blue:s=640x360:r=30:d=65","-an","-c:v","libx264","-pix_fmt","yuv420p"));
        var source=java.nio.file.Files.createTempFile("mkop-large-upload-test-",".mp4");
        try{
            java.nio.file.Files.write(source,clip);
            // A valid MP4 free atom makes the real upload exceed the old ceiling.
            try(var file=new java.io.RandomAccessFile(source.toFile(),"rw")){
                file.seek(file.length());file.writeInt(60*1024*1024);file.writeBytes("free");
                file.setLength(clip.length+60L*1024*1024);
            }
            var upload=new MockMultipartFile("files",clip){
                @Override public long getSize(){try{return java.nio.file.Files.size(source);}catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}}
                @Override public byte[] getBytes(){throw new AssertionError("The large original must be streamed to disk");}
                @Override public java.io.InputStream getInputStream()throws java.io.IOException{return java.nio.file.Files.newInputStream(source);}
            };
            assertTrue(upload.getSize()>VideoSanitizer.MAX_PREPARED_BYTES);
            byte[] clean=videos.sanitize(upload);
            assertTrue(clean.length<VideoSanitizer.MAX_PREPARED_BYTES);
            var result=probe(clean);videos.validate(result);
            assertEquals(65,result.path("format").path("duration").asDouble(),.1);
            assertEquals(640,result.path("streams").get(0).path("width").asInt());
            assertEquals(360,result.path("streams").get(0).path("height").asInt());
        }finally{java.nio.file.Files.deleteIfExists(source);}
    }
    @Test void rejectsAnActualStreamWhoseSizeDiffersFromItsDeclaration()throws Exception{
        byte[] clip=fixture();
        for(long declared:new long[]{clip.length-1L,clip.length+1L}){
            var upload=new MockMultipartFile("files",clip){@Override public long getSize(){return declared;}};
            assertThrows(ResponseStatusException.class,()->videos.sanitize(upload));
        }
    }
    @Test void rejectsUnsupportedCodecGeometryRateDurationRotationAndExtraStreams(){
        videos.validate(json.readTree(VALID));
        for(String bad:new String[]{VALID.replace("h264","hevc"),VALID.replace("yuv420p","yuv444p"),VALID.replace("360","100"),VALID.replace("360","2000"),VALID.replace("640","1800"),
                VALID.replace("30/1","0/0"),VALID.replace("30/1","120/1"),VALID.replace("3.2","91"),VALID.replace("3.2","2.9"),
                VALID.replace("\"bit_rate\":\"890000\"","\"bit_rate\":\"26000000\""),
                VALID.replace("\"codec_type\":\"video\"","\"side_data_list\":[{\"rotation\":90}],\"codec_type\":\"video\""),
                VALID.replace("}]}","},{\"codec_type\":\"subtitle\"}]}")}){
            assertThrows(ResponseStatusException.class,()->videos.validate(json.readTree(bad)));
        }
    }
    @Test void keepsLandscapeAndSquareVideosWithoutCroppingOrRotatingThem()throws Exception{
        for(String name:new String[]{"reel-valid.mp4","reel-horizontal.mp4","reel-square.mp4"}){
            byte[] original;try(var input=getClass().getResourceAsStream("/media/"+name)){original=input.readAllBytes();}
            byte[] clean=videos.sanitize(new MockMultipartFile("files",name,"video/mp4",original));
            var originalInfo=probe(original);var normalizedInfo=probe(clean);
            var before=originalInfo.path("streams").get(0);var after=normalizedInfo.path("streams").get(0);
            assertEquals(before.path("width").asInt(),after.path("width").asInt());
            assertEquals(before.path("height").asInt(),after.path("height").asInt());
            assertEquals(originalInfo.path("format").path("duration").asDouble(),normalizedInfo.path("format").path("duration").asDouble(),0.05);
        }
    }
    @Test void acceptsBothOrientationsAndSquareWithinConservativeBounds(){
        for(String valid:new String[]{VALID,VALID.replace("360","640").replace("\"height\":640","\"height\":360"),
                VALID.replace("\"height\":640","\"height\":360"),VALID.replace("360","1080").replace("640","1920"),
                VALID.replace("360","1920").replace("640","1080")}){
            assertDoesNotThrow(()->videos.validate(json.readTree(valid)));
        }
    }
    @Test void convertsHighResolutionCodecAndFrameRateWithoutChangingLandscape()throws Exception{
        byte[] source=generate(java.util.List.of("-f","lavfi","-i","color=c=blue:s=2560x1440:r=18:d=3.2","-an","-c:v","mpeg4","-q:v","8"));
        byte[] clean=videos.sanitize(new MockMultipartFile("files","camera.mp4","video/mp4",source));
        var after=probe(clean);var stream=after.path("streams").get(0);
        assertEquals(1920,stream.path("width").asInt());assertEquals(1080,stream.path("height").asInt());
        assertEquals("h264",stream.path("codec_name").asText());
        videos.validate(after);assertEquals(probe(source).path("format").path("duration").asDouble(),after.path("format").path("duration").asDouble(),.08);
    }
    @Test void convertsAudioSampleRateBeforeTheVersionIsReviewed()throws Exception{
        byte[] source=generate(java.util.List.of("-f","lavfi","-i","color=c=blue:s=640x360:r=30:d=3.2",
                "-f","lavfi","-i","anullsrc=r=44100:cl=stereo","-t","3.2","-c:v","mpeg4","-q:v","8","-c:a","aac","-ar","44100"));
        var clean=probe(videos.sanitize(new MockMultipartFile("files","audio.mp4","video/mp4",source)));
        videos.validate(clean);
        assertEquals(48000,clean.path("streams").get(1).path("sample_rate").asInt());
        assertEquals("aac",clean.path("streams").get(1).path("codec_name").asText());
    }
    @Test void convertsMovAviMkvWebmAndWmvToTheSameReviewedMp4()throws Exception{
        var containers=java.util.Map.of(
            "MOV",java.util.List.of("-c:v","prores_ks","-pix_fmt","yuv422p10le","-f","mov"),
            "avi",java.util.List.of("-c:v","mjpeg","-pix_fmt","yuvj420p","-f","avi"),
            "mkv",java.util.List.of("-c:v","libx264","-pix_fmt","yuv420p","-f","matroska"),
            "webm",java.util.List.of("-c:v","libvpx-vp9","-b:v","400k","-f","webm"),
            "wmv",java.util.List.of("-c:v","wmv2","-f","asf"));
        for(var container:containers.entrySet()){
            var arguments=new java.util.ArrayList<String>(java.util.List.of("-f","lavfi","-i","color=c=blue:s=640x360:r=30:d=3.2","-an"));
            arguments.addAll(container.getValue());byte[] source=generate(arguments);
            byte[] clean=assertDoesNotThrow(()->videos.sanitize(new MockMultipartFile("files","camera."+container.getKey(),"application/octet-stream",source)),container.getKey());
            var result=probe(clean);videos.validate(result);
            assertTrue(result.path("format").path("format_name").asText().contains("mp4"),container.getKey());
            assertEquals(640,result.path("streams").get(0).path("width").asInt(),container.getKey());
            assertEquals(360,result.path("streams").get(0).path("height").asInt(),container.getKey());
            assertEquals(3.2,result.path("format").path("duration").asDouble(),.15,container.getKey());
            if(container.getKey().equals("avi"))assertEquals("tv",result.path("streams").get(0).path("color_range").asText());
        }
        assertDoesNotThrow(()->videos.sanitize(new MockMultipartFile("files","clip.m4v","video/x-m4v",fixture())));
    }
    @Test void convertsWebmWithOpusAudioToAacMp4()throws Exception{
        byte[] source=generate(java.util.List.of("-f","lavfi","-i","color=c=blue:s=640x360:r=30:d=3.2",
                "-f","lavfi","-i","anullsrc=r=48000:cl=stereo","-t","3.2","-c:v","libvpx-vp9","-b:v","400k","-c:a","libopus","-f","webm"));
        var result=probe(videos.sanitize(new MockMultipartFile("files","recording.webm","video/webm",source)));
        videos.validate(result);assertEquals("aac",result.path("streams").get(1).path("codec_name").asText());
    }
    @Test void containerRecognitionNeverEnablesPlaylistOrAutomaticNetworkDemuxers(){
        for(String disguised:new String[]{"#EXTM3U\nhttps://evil.invalid/video","ffconcat version 1.0\nfile '/private/path'","<html>not a video</html>"}){
            assertThrows(ResponseStatusException.class,()->VideoSanitizer.inputDemuxer(java.util.Arrays.copyOf(disguised.getBytes(StandardCharsets.UTF_8),16)));
        }
    }
    @Test void appliesCameraRotationToPixelsAndRemovesPendingRotation()throws Exception{
            // Write the MP4 track's standard display matrix directly: ffmpeg 9 no
            // longer creates it through the legacy `-metadata rotate` option.
            byte[] rotated=fixture().clone();boolean found=false;
            for(int i=4;i<rotated.length-60;i++){
                if(rotated[i]=='t'&&rotated[i+1]=='k'&&rotated[i+2]=='h'&&rotated[i+3]=='d'){
                    int start=i+4;int matrix=start+((rotated[start]&255)==1?52:40);
                    var buffer=java.nio.ByteBuffer.wrap(rotated).order(java.nio.ByteOrder.BIG_ENDIAN);
                    int[] values={0,65536,0,-65536,0,0,0,0,1073741824};
                    for(int n=0;n<values.length;n++)buffer.putInt(matrix+n*4,values[n]);
                    found=true;break;
                }
            }
            assertTrue(found);assertEquals(90,Math.abs(probe(rotated).path("streams").get(0).path("side_data_list").get(0).path("rotation").asInt()));
            var after=probe(videos.sanitize(new MockMultipartFile("files","rotated.mp4","video/mp4",rotated)));
            videos.validate(after);assertEquals(640,after.path("streams").get(0).path("width").asInt());
            assertEquals(360,after.path("streams").get(0).path("height").asInt());
    }
    @Test void refusesUnboundedOrUnsupportedInputsBeforeConversion(){
        for(String bad:new String[]{VALID.replace("360","8000"),VALID.replace("3.2","91"),VALID.replace("h264","unknown"),
                VALID.replace("\"width\":360","\"width\":1000,\"sample_aspect_ratio\":\"2:1\""),
                VALID.replace("\"height\":640","\"height\":3000"),VALID.replace("30/1","200/1")}){
            assertThrows(ResponseStatusException.class,()->videos.conversionPlan(json.readTree(bad)));
        }
    }
    private byte[] generate(java.util.List<String> arguments)throws Exception{
        var output=java.nio.file.Files.createTempFile("mkop-video-conversion-test-",".mp4");
        var exe=java.nio.file.Path.of(System.getenv().getOrDefault("MKOP_VIDEO_TOOLS_DIRECTORY",".local/video-tools/bin"),System.getProperty("os.name").startsWith("Windows")?"ffmpeg.exe":"ffmpeg");
        var command=new java.util.ArrayList<String>(java.util.List.of(exe.toString(),"-nostdin","-v","error","-y","-threads","2","-filter_threads","1"));
        command.addAll(arguments);command.addAll(java.util.List.of("-threads","2",output.toString()));
        Process process=null;
        try{
            process=new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            assertTrue(process.waitFor(40,java.util.concurrent.TimeUnit.SECONDS));assertEquals(0,process.exitValue());
            return java.nio.file.Files.readAllBytes(output);
        }finally{if(process!=null&&process.isAlive()){process.destroyForcibly();process.waitFor(5,java.util.concurrent.TimeUnit.SECONDS);}java.nio.file.Files.deleteIfExists(output);}
    }
    private tools.jackson.databind.JsonNode probe(byte[] data)throws Exception{
        var file=java.nio.file.Files.createTempFile("mkop-video-test-",".mp4");
        try{
            java.nio.file.Files.write(file,data);
            var exe=java.nio.file.Path.of(System.getenv().getOrDefault("MKOP_VIDEO_TOOLS_DIRECTORY",".local/video-tools/bin"),System.getProperty("os.name").startsWith("Windows")?"ffprobe.exe":"ffprobe");
            var process=new ProcessBuilder(exe.toString(),"-v","error","-show_streams","-show_format","-of","json",file.toString()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try{var report=process.getInputStream().readNBytes(65537);assertTrue(process.waitFor(10,java.util.concurrent.TimeUnit.SECONDS));assertEquals(0,process.exitValue());return json.readTree(report);}
            finally{if(process.isAlive())process.destroyForcibly();}
        }finally{java.nio.file.Files.deleteIfExists(file);}
    }
    @Test void audioIsOptionalButWhenPresentMustBeCompatibleAac(){
        String audio=VALID.replace("}]}","},{\"codec_type\":\"audio\",\"codec_name\":\"aac\",\"sample_rate\":\"48000\",\"channels\":2,\"bit_rate\":\"96000\"}]}");
        videos.validate(json.readTree(audio));
        for(String bad:new String[]{audio.replace("aac","mp3"),audio.replace("48000","44100"),audio.replace("96000","256000"),audio.replace("\"channels\":2","\"channels\":6")}){
            assertThrows(ResponseStatusException.class,()->videos.validate(json.readTree(bad)));
        }
    }
    public static byte[] fixture()throws Exception{try(var input=VideoSanitizerTest.class.getResourceAsStream("/media/reel-valid.mp4")){return input.readAllBytes();}}
}
