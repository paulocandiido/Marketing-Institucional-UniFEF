package com.mkservice.mkoperation.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.web.filter.OncePerRequestFilter;

public final class ActivationRateLimitFilter extends OncePerRequestFilter {
    private final ConcurrentHashMap<String,Window> attempts=new ConcurrentHashMap<>();
    private static final long WINDOW=Duration.ofMinutes(5).toMillis();
    private static final int LIMIT=100;
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException,IOException {
        String path=request.getServletPath();
        if(path.isEmpty())path=request.getRequestURI();
        boolean publicDefinition="POST".equals(request.getMethod())&&java.util.List.of("/api/account-activation","/api/account-activation/inspect",
                "/api/password-recovery","/api/password-recovery/inspect").stream().anyMatch(route->
                org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.withDefaults().matcher(route).matches(request));
        if(publicDefinition){
            if(request.getContentLengthLong()>4096){SecurityResponses.write(response,413,"Solicitação excede o limite permitido.");return;}
            long now=System.currentTimeMillis();
            if(attempts.size()>=10_000)attempts.entrySet().removeIf(entry->now-entry.getValue().started()>=WINDOW);
            if(attempts.size()>=10_000||attempts.compute(request.getRemoteAddr(),(ip,old)->old==null||now-old.started()>=WINDOW
                    ?new Window(now,1):new Window(old.started(),Math.min(old.count()+1,LIMIT+1))).count()>LIMIT){
                response.setHeader("Retry-After","300");
                SecurityResponses.write(response,429,"Muitas tentativas de definição de senha. Aguarde e tente novamente.");return;
            }
        }
        chain.doFilter(publicDefinition?new RecoveryRequestBody(request):request,response);
    }
    private record Window(long started,int count) { }
}
