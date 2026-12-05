package com.mkservice.mkoperation.security;

import jakarta.servlet.http.HttpSessionListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.*;
import org.springframework.context.annotation.*;
import org.springframework.core.Ordered;

@Configuration
public class RequestProtectionConfiguration {
    @Bean SessionCapacity sessionCapacity(@Value("${mkoperation.security.maximum-sessions:2048}")int maximum){return new SessionCapacity(maximum);}
    @Bean ServletListenerRegistrationBean<HttpSessionListener> capacityListener(SessionCapacity capacity){return new ServletListenerRegistrationBean<>(capacity);}
    @Bean FilterRegistrationBean<RequestProtectionFilter> requestProtection(SessionCapacity capacity,
            @Value("${mkoperation.security.request-protection.enabled:true}")boolean enabled){
        var registration=new FilterRegistrationBean<>(new RequestProtectionFilter(capacity));
        registration.setName("requestProtection");registration.setOrder(Ordered.HIGHEST_PRECEDENCE+50);registration.setEnabled(enabled);
        return registration;
    }
}
