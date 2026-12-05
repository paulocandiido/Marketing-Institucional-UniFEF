package com.mkservice.mkoperation.security;

import jakarta.servlet.http.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Counts anonymous and authenticated sessions; a change of session ID does not allocate another slot. */
public final class SessionCapacity implements HttpSessionListener {
    private final AtomicInteger count=new AtomicInteger();
    private final int maximum;
    public SessionCapacity(int maximum){if(maximum<1)throw new IllegalArgumentException();this.maximum=maximum;}
    public boolean available(){return count.get()<maximum;}
    @Override public void sessionCreated(HttpSessionEvent event){
        if(count.incrementAndGet()>maximum){
            event.getSession().invalidate();
            SecurityEvents.record(SecurityEvents.Event.SESSION_CAPACITY);
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"Acesso temporariamente ocupado. Tente novamente em instantes.");
        }
    }
    @Override public void sessionDestroyed(HttpSessionEvent event){count.decrementAndGet();}
}
