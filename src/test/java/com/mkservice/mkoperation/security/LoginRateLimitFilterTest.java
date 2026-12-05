package com.mkservice.mkoperation.security;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class LoginRateLimitFilterTest {

    @Test
    void encodedLoginPathCannotBypassTheAttemptLimit() throws Exception {
        LoginAttemptLimiter limiter = saturatedLimiter();
        MockHttpServletRequest request = loginRequest("/api/auth/%6cogin");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        new LoginRateLimitFilter(limiter).doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader("Retry-After")).isEqualTo("300");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void contextPathDoesNotBypassTheAttemptLimit() throws Exception {
        MockHttpServletRequest request = loginRequest("/mkoperation/api/auth/%6cogin");
        request.setContextPath("/mkoperation");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        new LoginRateLimitFilter(saturatedLimiter()).doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void ordinaryLoginRequestContinuesWhenBelowTheLimit() throws Exception {
        MockHttpServletRequest request = loginRequest("/api/auth/login");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        new LoginRateLimitFilter(new LoginAttemptLimiter()).doFilter(request, response, chain);

        assertThat(chain.getRequest()).isSameAs(request);
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void nonLoginRequestsDoNotConsumeLoginAttempts() throws Exception {
        LoginAttemptLimiter limiter = saturatedLimiter();
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/courses");
        request.setServletPath("/api/courses");
        request.setRemoteAddr("192.0.2.1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        new LoginRateLimitFilter(limiter).doFilter(request, response, chain);

        assertThat(chain.getRequest()).isSameAs(request);
    }

    @Test
    void oversizedPasswordIsRejectedBeforeAuthenticationWithoutEchoingIt() throws Exception {
        String generatedInput = UUID.randomUUID().toString().repeat(3);
        MockHttpServletRequest request = loginRequest("/api/auth/login");
        request.setParameter("password", generatedInput);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        new LoginRateLimitFilter(new LoginAttemptLimiter()).doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).doesNotContain(generatedInput);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void utf8ByteLimitIsAppliedEvenWhenCharacterCountIsBelowSeventyTwo() throws Exception {
        String symbol = new String(Character.toChars(0x1F680));
        String generatedInput = UUID.randomUUID() + symbol.repeat(10);
        MockHttpServletRequest request = loginRequest("/api/auth/login");
        request.setParameter("password", generatedInput);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        new LoginRateLimitFilter(new LoginAttemptLimiter()).doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).doesNotContain(generatedInput);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void missingPasswordIsRejectedBeforeAuthentication() throws Exception {
        MockHttpServletRequest request = loginRequest("/api/auth/login");
        request.removeParameter("password");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        new LoginRateLimitFilter(new LoginAttemptLimiter()).doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void exactlySeventyTwoBytesContinueToAuthentication() throws Exception {
        String generatedInput = UUID.randomUUID().toString().repeat(2);
        MockHttpServletRequest request = loginRequest("/api/auth/login");
        request.setParameter("password", generatedInput);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        new LoginRateLimitFilter(new LoginAttemptLimiter()).doFilter(request, response, chain);

        assertThat(chain.getRequest()).isSameAs(request);
        assertThat(response.getStatus()).isEqualTo(200);
    }

    private LoginAttemptLimiter saturatedLimiter() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter();
        for (int attempt = 0; attempt < 10; attempt++) {
            assertThat(limiter.allow("192.0.2.1", "coordinator")).isTrue();
        }
        return limiter;
    }

    private MockHttpServletRequest loginRequest(String requestUri) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", requestUri);
        request.setServletPath("/api/auth/login");
        request.setRemoteAddr("192.0.2.1");
        request.setParameter("username", "coordinator");
        request.setParameter("password", UUID.randomUUID().toString());
        return request;
    }
}
