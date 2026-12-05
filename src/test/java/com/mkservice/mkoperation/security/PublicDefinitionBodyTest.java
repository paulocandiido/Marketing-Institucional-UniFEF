package com.mkservice.mkoperation.security;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.assertj.core.api.Assertions.*;

class PublicDefinitionBodyTest {
    @Test void allFourRoutesBoundUnknownLengthAndEncodedActivation()throws Exception{
        for(String path:java.util.List.of("/api/account-activation","/api/account-activation/inspect",
                "/api/password-recovery","/api/password-recovery/inspect","/api/%61ccount-activation")){
            var request=new MockHttpServletRequest("POST",path){@Override public long getContentLengthLong(){return -1;}};
            request.setServletPath(path);request.setRemoteAddr("192.0.2.15");request.setContent(new byte[8192]);
            var response=new MockHttpServletResponse();
            new ActivationRateLimitFilter().doFilter(request,response,(incoming,outgoing)->{
                assertThatThrownBy(()->incoming.getInputStream().readAllBytes()).isInstanceOf(RequestBodyTooLargeException.class);
            });
        }
    }
    @Test void readerAndBoundaryAreBoundedWithoutRejectingExactlyFourKiB()throws Exception{
        for(int size:new int[]{4096,4097}){
            var request=new MockHttpServletRequest();request.setContent("x".repeat(size).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var bounded=new RecoveryRequestBody(request);
            if(size==4096)assertThat(bounded.getReader().lines().findFirst().orElseThrow()).hasSize(4096);
            else assertThatThrownBy(()->{while(bounded.getReader().read()!=-1){}}).isInstanceOf(IOException.class);
        }
    }
    @Test void declaredOversizeIsRejectedBeforeTheChain()throws Exception{
        var request=new MockHttpServletRequest("POST","/api/account-activation");request.setServletPath("/api/account-activation");request.setContent(new byte[4097]);
        var response=new MockHttpServletResponse();
        new ActivationRateLimitFilter().doFilter(request,response,(a,b)->{throw new AssertionError("oversized body reached chain");});
        assertThat(response.getStatus()).isEqualTo(413);
    }
}
