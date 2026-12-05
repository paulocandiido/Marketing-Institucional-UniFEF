package com.mkservice.mkoperation.security;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class LoginDeviceProofTest {
    private User user(){return new User("Synthetic user","guilherme moraes","fixture@example.invalid",Role.MARKETING,"synthetic-hash");}
    private Cookie issue(LoginDeviceProof devices,User user){
        var request=new MockHttpServletRequest();request.setSecure(true);var response=new MockHttpServletResponse();devices.issue(user,request,response);
        String header=response.getHeader("Set-Cookie");assertThat(header).contains("HttpOnly","Secure","SameSite=Lax");
        return new Cookie(header.substring(0,header.indexOf('=')),header.substring(header.indexOf('=')+1,header.indexOf(';')));
    }
    @Test void anotherOriginsFailuresDoNotBlockAPreviouslyAuthenticatedBrowser(){
        var user=user();var users=mock(UserRepository.class);when(users.findById(user.getId())).thenReturn(Optional.of(user));
        var devices=new LoginDeviceProof(users);Cookie cookie=issue(devices,user);var request=new MockHttpServletRequest();request.setSecure(true);request.setCookies(cookie);
        var limiter=new LoginAttemptLimiter();for(int i=0;i<10;i++)limiter.loginFailed(user.getUsername(),null);
        assertThat(limiter.allowLogin("192.0.2.1",user.getUsername(),null)).isFalse();
        String proof=devices.verified(request,"GUILHERME   MORAES");assertThat(proof).isNotNull();
        assertThat(limiter.allowLogin("192.0.2.2",user.getUsername(),proof)).isTrue();
        for(int i=0;i<10;i++)limiter.loginFailed(user.getUsername(),proof);
        assertThat(limiter.allowLogin("192.0.2.3",user.getUsername(),proof)).isFalse();
    }
    @Test void copiedOrInventedCookieCannotAuthorizeAnotherAccountAndRevisionInvalidatesTheProof(){
        var user=user();var users=mock(UserRepository.class);when(users.findById(user.getId())).thenReturn(Optional.of(user));
        var devices=new LoginDeviceProof(users);var request=new MockHttpServletRequest();request.setSecure(true);request.setCookies(issue(devices,user));
        assertThat(devices.verified(request,"another person")).isNull();
        user.invalidateSessions();assertThat(devices.verified(request,user.getUsername())).isNull();
        request.setCookies(new Cookie(LoginDeviceProof.HOST_COOKIE,"A".repeat(43)));assertThat(devices.verified(request,user.getUsername())).isNull();
    }
    @Test void successfulLoginAndSensitiveOperationsDoNotConsumeTheAccountsFailureQuota(){
        var limiter=new LoginAttemptLimiter();var user=user();
        for(int i=0;i<20;i++){
            assertThat(limiter.allowLogin("192.0.2."+i,user.getUsername(),null)).isTrue();limiter.loginSucceeded(user.getUsername());
            limiter.allowSensitive("password",user.getId());
        }
        assertThat(limiter.allowLogin("192.0.2.50",user.getUsername(),null)).isTrue();
    }
}
