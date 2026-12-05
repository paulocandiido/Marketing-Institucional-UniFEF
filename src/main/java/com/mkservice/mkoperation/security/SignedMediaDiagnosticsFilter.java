package com.mkservice.mkoperation.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

/** Bounded delivery diagnostics; never logs query strings, credentials, headers or media bytes. */
public final class SignedMediaDiagnosticsFilter extends OncePerRequestFilter {
    private static final String UUID="[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}";
    private static final Pattern ROUTE=Pattern.compile("^/api/meta/media/("+UUID+")/("+UUID+")$");
    private long window=System.nanoTime();private int samples;
    private synchronized boolean reserve(){
        long now=System.nanoTime();if(now-window>=60_000_000_000L){window=now;samples=0;}
        return samples++<120;
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException{
        String path=request.getServletPath();if(path.isEmpty())path=request.getRequestURI();
        var route=ROUTE.matcher(path);
        if(!Set.of("GET","HEAD").contains(request.getMethod())||!route.matches()||!reserve()){chain.doFilter(request,response);return;}
        long start=System.nanoTime();boolean completed=false;
        try{chain.doFilter(request,response);completed=true;}
        finally{LoggerFactory.getLogger(getClass()).info("SIGNED_MEDIA_FETCH destination={} media={} method={} status={} range={} ms={}",
                route.group(1),route.group(2),request.getMethod(),completed?response.getStatus():500,
                request.getHeader("Range")!=null,(System.nanoTime()-start)/1_000_000);}
    }
}
