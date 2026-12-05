package com.mkservice.mkoperation.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

public class LoginRateLimitFilter extends OncePerRequestFilter {
    private static final RequestMatcher LOGIN_REQUEST = PathPatternRequestMatcher.withDefaults()
            .matcher(HttpMethod.POST, "/api/auth/login");
    private final LoginAttemptLimiter limiter;
    private final LoginDeviceProof devices;
    private final java.util.concurrent.Semaphore verification=new java.util.concurrent.Semaphore(2);
    static final String DEVICE_ATTRIBUTE=LoginRateLimitFilter.class.getName()+".device";
    public LoginRateLimitFilter(LoginAttemptLimiter limiter) { this(limiter,null); }
    public LoginRateLimitFilter(LoginAttemptLimiter limiter,LoginDeviceProof devices) { this.limiter = limiter;this.devices=devices; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (LOGIN_REQUEST.matches(request)) {
            String device=devices==null?null:devices.verified(request,request.getParameter("username"));
            if(device!=null)request.setAttribute(DEVICE_ATTRIBUTE,device);
            if (!limiter.allowLogin(request.getRemoteAddr(), request.getParameter("username"),device)) {
                SecurityEvents.record(SecurityEvents.Event.REQUEST_THROTTLED);
                response.setHeader("Retry-After", "300");
                SecurityResponses.write(response, 429, "Limite de tentativas atingido. Aguarde para tentar novamente.");
                return;
            }
            String password = request.getParameter("password");
            if (password == null || password.getBytes(StandardCharsets.UTF_8).length > 72) {
                SecurityResponses.write(response, 401, "Credenciais inválidas.");
                return;
            }
            if(!verification.tryAcquire()){
                SecurityEvents.record(SecurityEvents.Event.REQUEST_THROTTLED);
                response.setHeader("Retry-After","2");SecurityResponses.write(response,429,"Acesso temporariamente ocupado. Tente novamente em instantes.");return;
            }
            try{chain.doFilter(request,response);}finally{verification.release();}
            return;
        }
        chain.doFilter(request, response);
    }
}
