package com.mkservice.mkoperation.security;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.security.web.util.matcher.RequestMatcher;

/** Only the completion redispatch of an already authenticated SSE request. Never an initial request. */
public final class SessionAsyncContinuation implements RequestMatcher {
    public static final String AUTHENTICATED_USER=SessionAsyncContinuation.class.getName()+".user";
    @Override public boolean matches(HttpServletRequest request){
        String path=request.getServletPath();if(path.isEmpty())path=request.getRequestURI().substring(request.getContextPath().length());
        return request.getDispatcherType()==DispatcherType.ASYNC&&"GET".equals(request.getMethod())
                &&"/api/session/events".equals(path)
                &&request.getAttribute(AUTHENTICATED_USER) instanceof UUID;
    }
}
