package com.mkservice.mkoperation.security;

import jakarta.servlet.http.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.assertj.core.api.Assertions.*;

class RequestProtectionTest {
    @Test void slowAnonymousBodiesLeaveRoomForOtherRequestsAndReleaseTheirSlots()throws Exception{
        var filter=new RequestProtectionFilter(new SessionCapacity(20));
        var entered=new java.util.concurrent.CountDownLatch(4);var release=new java.util.concurrent.CountDownLatch(1);
        var executor=java.util.concurrent.Executors.newFixedThreadPool(4);
        var jobs=new java.util.ArrayList<java.util.concurrent.Future<?>>();
        try{
            for(int i=0;i<4;i++)jobs.add(executor.submit(()->{
                var request=new MockHttpServletRequest("POST","/api/account-activation/inspect");
                request.setRemoteAddr("192.0.2.10");request.setContentType("application/json");
                try{filter.doFilter(request,new MockHttpServletResponse(),(a,b)->{
                    entered.countDown();try{if(!release.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("Fixture timed out");}
                    catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IOException(interrupted);}
                });}catch(Exception failure){throw new RuntimeException(failure);}
            }));
            assertThat(entered.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var fifth=new MockHttpServletRequest("POST","/api/auth/login"){@Override public jakarta.servlet.ServletInputStream getInputStream(){throw new AssertionError("Rejected body was read");}};
            fifth.setRemoteAddr("192.0.2.11");fifth.setContentType("application/x-www-form-urlencoded");var busy=new MockHttpServletResponse();
            filter.doFilter(fifth,busy,(a,b)->{throw new AssertionError("No anonymous slot");});assertThat(busy.getStatus()).isEqualTo(503);
            var read=new MockHttpServletRequest("GET","/api/runtime");read.setRemoteAddr("192.0.2.12");var available=new MockHttpServletResponse();
            filter.doFilter(read,available,(a,b)->{});assertThat(available.getStatus()).isEqualTo(200);
            release.countDown();for(var job:jobs)job.get(10,java.util.concurrent.TimeUnit.SECONDS);
            var after=new MockHttpServletRequest("POST","/api/account-activation/inspect");after.setRemoteAddr("192.0.2.13");after.setContentType("application/json");
            var recovered=new MockHttpServletResponse();filter.doFilter(after,recovered,(a,b)->{});assertThat(recovered.getStatus()).isEqualTo(200);
        }finally{release.countDown();executor.shutdownNow();}
    }
    @Test void chunkedFormsAreBoundedBeforeTheContainersParameterParser()throws Exception{
        var request=new MockHttpServletRequest("POST","/api/auth/login"){@Override public long getContentLengthLong(){return -1;}};
        request.setRemoteAddr("192.0.2.1");request.setServletPath("/api/auth/login");request.setContentType("application/x-www-form-urlencoded");
        request.setContent(("username=abc&password="+"x".repeat(8192)).getBytes(StandardCharsets.UTF_8));
        var response=new MockHttpServletResponse();
        new RequestProtectionFilter(new SessionCapacity(20)).doFilter(request,response,(a,b)->{throw new AssertionError("Unbounded form reached authentication");});
        assertThat(response.getStatus()).isEqualTo(413);
    }
    @Test void safeFormValuesAreDecodedOnceAndDuplicateFieldsAreRefused()throws Exception{
        var request=new MockHttpServletRequest();request.setContent("username=Guilherme+Moraes&password=some%2Bvalue".getBytes(StandardCharsets.UTF_8));
        var bounded=new BoundedFormRequest(request,4096);
        assertThat(bounded.getParameter("username")).isEqualTo("Guilherme Moraes");assertThat(bounded.getParameter("password")).isEqualTo("some+value");
        request.setContent("username=first&username=second".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(()->new BoundedFormRequest(request,4096)).isInstanceOf(IOException.class);
    }
    @Test void anonymousMultipartIsRejectedWithoutReadingAnyFile()throws Exception{
        var request=new MockHttpServletRequest("POST","/api/publications"){@Override public jakarta.servlet.ServletInputStream getInputStream(){throw new AssertionError("Anonymous multipart was read");}};
        request.setRemoteAddr("192.0.2.2");request.setContentType("multipart/form-data; boundary=example");
        var response=new MockHttpServletResponse();
        new RequestProtectionFilter(new SessionCapacity(20)).doFilter(request,response,(a,b)->{throw new AssertionError();});
        assertThat(response.getStatus()).isEqualTo(401);
    }
    @Test void anonymousSessionCreationHasASmallPerOriginBurst()throws Exception{
        var filter=new RequestProtectionFilter(new SessionCapacity(2048));int accepted=0,rejected=0;
        for(int i=0;i<70;i++){
            var request=new MockHttpServletRequest("GET","/api/auth/csrf");request.setServletPath("/api/auth/csrf");request.setRemoteAddr("192.0.2.3");var response=new MockHttpServletResponse();
            filter.doFilter(request,response,(a,b)->{});if(response.getStatus()==200)accepted++;else if(response.getStatus()==503)rejected++;
        }
        assertThat(accepted).isLessThanOrEqualTo(61);assertThat(rejected).isGreaterThanOrEqualTo(9);
    }
    @Test void streamLimitsAlsoApplyToUnknownLengthJson()throws Exception{
        var request=new MockHttpServletRequest("POST","/api/courses"){@Override public long getContentLengthLong(){return -1;}};
        request.setRemoteAddr("192.0.2.4");request.setContentType("application/json");request.setContent(new byte[6*1024*1024]);
        var response=new MockHttpServletResponse();
        new RequestProtectionFilter(new SessionCapacity(20)).doFilter(request,response,(a,b)->{a.getInputStream().readAllBytes();});
        assertThat(response.getStatus()).isEqualTo(413);
    }
}
