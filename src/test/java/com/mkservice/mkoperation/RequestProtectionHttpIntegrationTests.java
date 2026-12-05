package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.repository.UserRepository;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "server.address=127.0.0.1","mkoperation.security.request-protection.enabled=true",
    "mkoperation.scheduler.enabled=false","mkoperation.real-publishing.worker-enabled=false"})
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named="MKOP_TEST_DB_URL",matches="jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class RequestProtectionHttpIntegrationTests {
    @Value("${local.server.port}")int port;
    @Autowired UserRepository users;@Autowired PasswordEncoder encoder;
    private final JsonMapper json=JsonMapper.builder().build();
    private HttpClient client(){return HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).connectTimeout(Duration.ofSeconds(5)).build();}
    private HttpRequest.Builder request(String path){return HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(15));}
    private String[] csrf(HttpClient client)throws Exception{
        var response=client.send(request("/api/auth/csrf").GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,response.statusCode());
        assertTrue(response.headers().allValues("Set-Cookie").stream().noneMatch(h->h.startsWith("JSESSIONID=")),"Anonymous CSRF must not allocate a server session");
        var token=json.readTree(response.body());return new String[]{token.path("headerName").asString(),token.path("token").asString()};
    }
    @Test void realChunkedActivationAndLoginFormsCannotBypassBodyLimits()throws Exception{
        var client=client();var token=csrf(client);
        for(String path:new String[]{"/api/account-activation/inspect","/api/password-recovery/inspect","/api/auth/login"}){
            boolean login=path.endsWith("login");
            byte[] data=(login?"username=synthetic&password="+"x".repeat(8192):"{\"token\":\""+"x".repeat(8192)+"\"}").getBytes(StandardCharsets.UTF_8);
            var response=client.send(request(path).header(token[0],token[1]).header("Content-Type",login?"application/x-www-form-urlencoded":"application/json")
                    .POST(HttpRequest.BodyPublishers.ofInputStream(()->new ByteArrayInputStream(data))).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(413,response.statusCode(),path);assertFalse(response.body().contains("x".repeat(30)));
        }
    }
    @Test void realSessionLoginAndMultipartContractStillWorkWithTheAdmissionFilter()throws Exception{
        String name=UUID.randomUUID().toString(),password=UUID.randomUUID().toString().substring(0,8);
        users.saveAndFlush(new User("HTTP synthetic user",name,name+"@example.invalid",Role.MARKETING,encoder.encode(password)));
        var client=client();var token=csrf(client);
        String form="username="+URLEncoder.encode(name,StandardCharsets.UTF_8)+"&password="+URLEncoder.encode(password,StandardCharsets.UTF_8);
        var response=client.send(request("/api/auth/login").header(token[0],token[1]).header("Content-Type","application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(204,response.statusCode());
        assertTrue(response.headers().allValues("Set-Cookie").stream().anyMatch(h->h.startsWith("MKOP_LOGIN_DEVICE=")&&h.contains("HttpOnly")));
        assertEquals(200,client.send(request("/api/me").GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
        token=csrf(client);
        // The real header path is accepted before multipart parsing; malformed file data is a normal 400.
        String body="--bounded\r\nContent-Disposition: form-data; name=\"files\"; filename=\"bad.png\"\r\nContent-Type: image/png\r\n\r\nnot-an-image\r\n--bounded--\r\n";
        var invalid=client.send(request("/api/incoming-media").header(token[0],token[1]).header("Content-Type","multipart/form-data; boundary=bounded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(400,invalid.statusCode());
        var noHeader=client.send(request("/api/incoming-media").header("Content-Type","multipart/form-data; boundary=bounded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(403,noHeader.statusCode());
        assertEquals(403,client.send(request("/api/auth/logout").POST(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.discarding()).statusCode());
        assertEquals(200,client.send(request("/api/me").GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
        assertEquals(204,client.send(request("/api/auth/logout").header(token[0],token[1]).POST(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.discarding()).statusCode());
        assertEquals(401,client.send(request("/api/me").GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
    }
}
