import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.time.Duration;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.*;
import javax.imageio.ImageIO;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Standalone read-only diagnostic. No container creation or media_publish exists here. */
class InstagramReadDiagnostics {
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final Set<String> USERS=Set.of("curso.sistemas","instituicaofef");
    static final Set<String> SCOPES=Set.of("instagram_business_basic","instagram_business_content_publish");
    static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
    public static void main(String[] args) {
        try {
            if(args.length==1&&args[0].equals("--self-test")){selfTest();return;}
            if(args.length==1&&args[0].equals("--sanitize-fetches")){sanitizeFetches();return;}
            if(args.length!=4)throw new IllegalArgumentException();
            var input=JSON.readTree(Files.readAllBytes(Path.of(args[0])));
            var credentials=Path.of("/etc/unifef-comunica/credentials");
            String version=Files.readString(credentials.resolve("MKOP_META_GRAPH_VERSION")).strip();
            if(!version.matches("v[0-9]{1,3}\\.[0-9]{1,2}"))throw new IllegalArgumentException();
            byte[] key=Base64.getDecoder().decode(Files.readString(credentials.resolve("MKOP_META_TOKEN_KEY")).strip());
            if(key.length!=32)throw new IllegalArgumentException();
            var report=new LinkedHashMap<String,Object>();var accounts=new ArrayList<Object>();
            try {
                for(var account:input){
                    String username=account.path("username").asText();
                    if(!USERS.contains(username))throw new IllegalArgumentException();
                    var row=new LinkedHashMap<String,Object>();row.put("username",username);
                    row.put("storedConnected",account.path("status").asText().equals("CONNECTED"));
                    row.put("tokenNotExpired",account.path("token_not_expired").asBoolean());
                    row.put("storedPublishingScope",Arrays.asList(account.path("scopes").asText().split(",")).containsAll(SCOPES));
                    String token=null;
                    try {
                        token=decrypt(key,UUID.fromString(account.path("account_id").asText()),account.path("instagram_user_id").asText(),Base64.getMimeDecoder().decode(account.path("ciphertext").asText()));
                        row.put("tokenDecryption",true);
                        row.put("identity",get(version,"me?fields=user_id,username,account_type",token,account));
                        row.put("permissions",get(version,"me/permissions",token,account));
                    }catch(Exception exception){row.put("diagnosticFailure",safeException(exception));}
                    finally{token=null;}
                    accounts.add(row);
                }
                var attempts=new ArrayList<Object>();boolean probed=false;
                URI origin=runtimeOrigin();
                report.put("publicEndpoint",publicEndpoint(origin));
                for(var attempt:JSON.readTree(Files.readAllBytes(Path.of(args[2])))){
                    var row=attemptSummary(attempt);
                    if(!probed&&attempt.path("status").asText().equals("SENDING")&&Set.of("CLAIMED","PREPARING","ASSEMBLING","PUBLISHING").contains(attempt.path("attempt_state").asText())){
                        probed=true;row.put("activeMediaProbe",probeMedia(origin,key,attempt));
                    }
                    attempts.add(row);
                }
                report.put("recentAttempts",attempts);report.put("activeMediaProbed",probed);
                var fetches=new ArrayList<Object>();
                Set<String> destinations=new HashSet<>();for(var item:attempts)destinations.add(((Map<?,?>)item).get("destination_id").toString());
                for(var event:JSON.readTree(Files.readAllBytes(Path.of(args[3])))){
                    String destination=event.path("destination").asText();
                    if(!destinations.contains(destination)||fetches.size()>=120)continue;
                    var row=new LinkedHashMap<String,Object>();row.put("destination",UUID.fromString(destination).toString());row.put("media",UUID.fromString(event.path("media").asText()).toString());
                    String method=event.path("method").asText();if(!Set.of("GET","HEAD").contains(method))continue;
                    row.put("method",method);row.put("httpStatus",event.path("status").asInt());row.put("range",event.path("range").asBoolean());row.put("milliseconds",event.path("ms").asLong());row.put("atUtc",java.time.Instant.parse(event.path("atUtc").asText()).toString());fetches.add(row);
                }
                report.put("recentMediaFetches",fetches);
            }finally{Arrays.fill(key,(byte)0);}
            report.put("accounts",accounts);
            var images=new ArrayList<Object>();
            for(var source:JSON.readTree(Files.readAllBytes(Path.of(args[1])))){
                byte[] bytes=Base64.getMimeDecoder().decode(source.path("bytes").asText());
                var row=new LinkedHashMap<String,Object>();row.put("position",source.path("position").asInt());
                row.put("contentType",source.path("content_type").asText());row.put("length",bytes.length);
                row.put("digestMatches",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals(source.path("digest").asText()));
                try(var stream=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))){
                    var readers=ImageIO.getImageReaders(stream);
                    if(readers.hasNext()){var reader=readers.next();try{reader.setInput(stream);row.put("format",reader.getFormatName());row.put("width",reader.getWidth(0));row.put("height",reader.getHeight(0));}finally{reader.dispose();}}
                }
                Arrays.fill(bytes,(byte)0);images.add(row);
            }
            report.put("publicationImages",images);report.put("readOnly",true);report.put("graphVersion",version);
            System.out.println(JSON.writeValueAsString(report));
            System.out.println("UNIFEF_INSTAGRAM_READ_DIAGNOSTIC_OK");
        }catch(Exception exception){System.err.println("Diagnostico interrompido: "+safeException(exception));System.exit(1);}
    }
    static Map<String,Object> fetchEvent(String line){
        try{
            var source=JSON.readTree(line);
            String uid="[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}";
            var match=java.util.regex.Pattern.compile("SIGNED_MEDIA_FETCH destination=("+uid+") media=("+uid+") method=(GET|HEAD) status=([1-5][0-9]{2}) range=(true|false) ms=([0-9]{1,12})$").matcher(source.path("MESSAGE").asText());
            if(!match.find())return null;
            return Map.of("destination",match.group(1),"media",match.group(2),"method",match.group(3),"status",Integer.parseInt(match.group(4)),"range",Boolean.parseBoolean(match.group(5)),"ms",Long.parseLong(match.group(6)),"atUtc",java.time.Instant.ofEpochMilli(Long.parseLong(source.path("__REALTIME_TIMESTAMP").asText())/1000).toString());
        }catch(Exception invalid){return null;}
    }
    static void sanitizeFetches()throws Exception{
        var rows=new ArrayDeque<Map<String,Object>>();
        try(var reader=new java.io.BufferedReader(new java.io.InputStreamReader(System.in,StandardCharsets.UTF_8))){
            String line;int lines=0;while((line=reader.readLine())!=null&&lines++<2000){
                if(line.length()>65536)continue;var event=fetchEvent(line);if(event==null)continue;
                if(rows.size()>=120)rows.removeFirst();rows.addLast(event);
            }
        }
        System.out.println(JSON.writeValueAsString(rows));
    }
    static URI runtimeOrigin()throws Exception{
        for(String line:Files.readAllLines(Path.of("/etc/unifef-comunica/runtime.env"))){
            if(line.startsWith("MKOP_REAL_PUBLIC_BASE_URI="))return checkedOrigin(line.substring(line.indexOf('=')+1));
        }
        throw new IllegalArgumentException();
    }
    static URI checkedOrigin(String value){
        URI uri=URI.create(value.strip());
        if(!"https".equals(uri.getScheme())||!"vps73354.publiccloud.com.br".equals(uri.getHost())||uri.getRawUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null||uri.getPort()!=-1&&uri.getPort()!=443||!Set.of("","/").contains(uri.getPath()))throw new IllegalArgumentException();
        return uri;
    }
    static Map<String,Object> publicEndpoint(URI origin){
        var row=new LinkedHashMap<String,Object>();
        try{row.put("dnsContainsLoopback",Arrays.stream(java.net.InetAddress.getAllByName(origin.getHost())).anyMatch(java.net.InetAddress::isLoopbackAddress));}
        catch(Exception failure){row.put("dnsFailure",true);}
        row.put("runtime",probe(origin.resolve("/api/runtime"),"GET",false));
        URI expired=origin.resolve("/api/meta/media/00000000-0000-0000-0000-000000000001/00000000-0000-0000-0000-000000000002?attempt=00000000-0000-0000-0000-000000000003&expires=1&signature="+"A".repeat(43));
        row.put("expiredGet",probe(expired,"GET",false));row.put("expiredHead",probe(expired,"HEAD",false));return row;
    }
    static Map<String,Object> attemptSummary(JsonNode source){
        var row=new LinkedHashMap<String,Object>();
        for(String field:List.of("destination_id","publication_id")){row.put(field,UUID.fromString(source.path(field).asText()).toString());}
        if(!USERS.contains(source.path("username").asText()))throw new IllegalArgumentException();
        row.put("username",source.path("username").asText());
        for(String field:List.of("status","attempt_state","format","latest_code")){
            String value=source.path(field).asText("");row.put(field,value.matches("[A-Z0-9_]{1,80}")?value:"UNAVAILABLE");
        }
        for(String field:List.of("current_revision","publisher_active","publisher_can_publish","access_version_matches","publishing_version_matches","confirmed_revision_matches","connection_revision_matches"))row.put(field,source.path(field).asBoolean());
        return row;
    }
    static Map<String,Object> probeMedia(URI origin,byte[] key,JsonNode attempt){
        try{
            UUID destination=UUID.fromString(attempt.path("destination_id").asText()),media=UUID.fromString(attempt.path("media_id").asText()),attemptKey=UUID.fromString(attempt.path("attempt_key").asText());
            long expires=java.time.Instant.now().plusSeconds(60).getEpochSecond();
            Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));
            String signature=Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(("mkoperation:media:v1:"+destination+":"+media+":"+attemptKey+":"+expires).getBytes(StandardCharsets.UTF_8)));
            URI uri=origin.resolve("/api/meta/media/"+destination+"/"+media+"?attempt="+attemptKey+"&expires="+expires+"&signature="+signature);
            return Map.of("head",probe(uri,"HEAD",false),"range",probe(uri,"GET",true));
        }catch(Exception failure){return Map.of("diagnosticFailure",safeException(failure));}
    }
    static Map<String,Object> probe(URI uri,String method,boolean range){
        long start=System.nanoTime();var row=new LinkedHashMap<String,Object>();
        try{
            var request=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).method(method,HttpRequest.BodyPublishers.noBody());
            if(range)request.header("Range","bytes=0-31");
            var response=HTTP.send(request.build(),HttpResponse.BodyHandlers.ofInputStream());
            try(var body=response.body()){body.readNBytes(33);}
            row.put("httpStatus",response.statusCode());
            String type=response.headers().firstValue("Content-Type").orElse("").split(";",2)[0];
            row.put("contentType",Set.of("image/jpeg","video/mp4","application/json","application/problem+json").contains(type)?type:"OTHER");
            row.put("contentLength",response.headers().firstValueAsLong("Content-Length").orElse(-1));
        }catch(Exception failure){if(failure instanceof InterruptedException)Thread.currentThread().interrupt();row.put("transportFailure",safeException(failure));}
        row.put("milliseconds",(System.nanoTime()-start)/1000000);return row;
    }
    static Map<String,Object> get(String version,String edge,String token,JsonNode account) {
        try{
            var request=HttpRequest.newBuilder(URI.create("https://graph.instagram.com/"+version+"/"+edge)).timeout(Duration.ofSeconds(10)).header("Authorization","Bearer "+token).header("Accept","application/json").GET().build();
            var response=HTTP.send(request,HttpResponse.BodyHandlers.ofInputStream());
            byte[] bytes;try(var body=response.body()){bytes=body.readNBytes(65537);}
            var result=summarize(response.statusCode(),bytes);
            if(response.statusCode()==200&&bytes.length<=65536){
                var node=JSON.readTree(bytes);
                if(edge.startsWith("me?")&&node.path("data").isArray()&&node.path("data").size()==1)node=node.path("data").get(0);
                if(edge.startsWith("me?")){
                    result.put("accountIdMatches",node.path("user_id").asText().equals(account.path("instagram_user_id").asText()));
                    result.put("usernameMatches",node.path("username").asText().equalsIgnoreCase(account.path("username").asText()));
                    String type=node.path("account_type").asText();result.put("accountType",Set.of("BUSINESS","MEDIA_CREATOR").contains(type)?type:"UNRECOGNIZED");
                }else{
                    var granted=new HashSet<String>();for(var permission:node.path("data")){if(permission.path("status").asText().equals("granted"))granted.add(permission.path("permission").asText());}
                    for(String scope:SCOPES)result.put(scope,granted.contains(scope));
                }
            }
            return result;
        }catch(Exception exception){if(exception instanceof InterruptedException)Thread.currentThread().interrupt();return new LinkedHashMap<>(Map.of("transportFailure",safeException(exception)));}
    }
    static Map<String,Object> summarize(int status,byte[] body){
        var result=new LinkedHashMap<String,Object>();result.put("httpStatus",status);
        if(body.length>65536){result.put("responseTooLarge",true);return result;}
        try{var error=JSON.readTree(body).path("error");for(String field:List.of("code","error_subcode")){var value=error.path(field);if(value.isIntegralNumber()&&value.asLong()>=0&&value.asLong()<=Integer.MAX_VALUE)result.put(field,value.asInt());}}
        catch(RuntimeException exception){result.put("invalidJson",true);}
        return result;
    }
    static String decrypt(byte[] key,UUID account,String user,byte[] envelope)throws Exception{
        if(!user.matches("[0-9]{1,100}")||envelope.length<30||envelope.length>16413||envelope[0]!=1)throw new IllegalArgumentException();
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,envelope,1,12));
        cipher.updateAAD(("mkoperation:meta:v1:"+account+":"+user).getBytes(StandardCharsets.UTF_8));
        byte[] plain=cipher.doFinal(envelope,13,envelope.length-13);
        try{return new String(plain,StandardCharsets.UTF_8);}finally{Arrays.fill(plain,(byte)0);}
    }
    static String safeException(Exception exception){return exception instanceof javax.net.ssl.SSLException?"TLS_FAILURE":exception instanceof HttpTimeoutException?"HTTP_TIMEOUT":exception instanceof java.net.ConnectException?"CONNECT_FAILURE":exception instanceof javax.crypto.AEADBadTagException?"TOKEN_DECRYPTION_FAILED":"CHECK_FAILED";}
    static void selfTest()throws Exception{
        String secret="synthetic-secret-never-in-report";
        var report=summarize(400,("{\"error\":{\"code\":9004,\"error_subcode\":2207052,\"message\":\""+secret+"\",\"fbtrace_id\":\""+secret+"\"}}").getBytes(StandardCharsets.UTF_8));
        if(!report.get("code").equals(9004)||!report.get("error_subcode").equals(2207052)||JSON.writeValueAsString(report).contains(secret))throw new AssertionError();
        if(!summarize(502,new byte[65537]).containsKey("responseTooLarge"))throw new AssertionError();
        if(!summarize(500,new byte[]{1,2,3}).containsKey("invalidJson"))throw new AssertionError();
        byte[] key=new byte[32],nonce=new byte[12];new SecureRandom().nextBytes(key);new SecureRandom().nextBytes(nonce);UUID account=UUID.randomUUID();String user="12345";
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));cipher.updateAAD(("mkoperation:meta:v1:"+account+":"+user).getBytes(StandardCharsets.UTF_8));byte[] encrypted=cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
        byte[] envelope=java.nio.ByteBuffer.allocate(13+encrypted.length).put((byte)1).put(nonce).put(encrypted).array();
        if(!decrypt(key,account,user,envelope).equals(secret))throw new AssertionError();
        boolean refused=false;try{decrypt(key,UUID.randomUUID(),user,envelope);}catch(javax.crypto.AEADBadTagException expected){refused=true;}if(!refused)throw new AssertionError();
        refused=false;try{checkedOrigin("https://attacker.invalid/");}catch(IllegalArgumentException expected){refused=true;}if(!refused)throw new AssertionError();
        var source=JSON.readTree("{\"destination_id\":\""+account+"\",\"publication_id\":\""+UUID.randomUUID()+"\",\"username\":\"curso.sistemas\",\"attempt_key\":\""+secret+"\",\"message\":\""+secret+"\",\"status\":\"FAILED\",\"latest_code\":\"META_API_9004_2207052\"}");
        String summary=JSON.writeValueAsString(attemptSummary(source));if(summary.contains(secret)||!summary.contains("META_API_9004_2207052"))throw new AssertionError();
        if(!checkedOrigin("https://vps73354.publiccloud.com.br").getHost().equals("vps73354.publiccloud.com.br"))throw new AssertionError();
        String event=JSON.writeValueAsString(Map.of("MESSAGE","logger: SIGNED_MEDIA_FETCH destination="+account+" media="+account+" method=GET status=206 range=true ms=15","__REALTIME_TIMESTAMP","1794146400000000","private",secret));
        var safe=fetchEvent(event);if(safe==null||JSON.writeValueAsString(safe).contains(secret)||!safe.get("status").equals(206))throw new AssertionError();
        if(fetchEvent("not-json-"+secret)!=null)throw new AssertionError();
        if(fetchEvent(JSON.writeValueAsString(Map.of("MESSAGE",secret,"__REALTIME_TIMESTAMP","1")))!=null)throw new AssertionError();
        System.out.println("11 verificacoes offline de diagnostico aprovadas. Sem rede, tokens ou URLs de midia no relatorio.");
    }
}
