package com.mkservice.mkoperation.security;
import java.io.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.junit.jupiter.api.Assertions.*;
class RecoveryRequestBodyTest {
    @Test void chunkedBodyCannotBypassSizeBound()throws Exception{var request=new MockHttpServletRequest();request.setContent(new byte[5000]);var limited=new RecoveryRequestBody(request);assertThrows(IOException.class,()->limited.getInputStream().readAllBytes());}
    @Test void normalJsonIsPreserved()throws Exception{var request=new MockHttpServletRequest();request.setContent("{\"identifier\":\"ana\"}".getBytes());assertArrayEquals(request.getContentAsByteArray(),new RecoveryRequestBody(request).getInputStream().readAllBytes());}
}
