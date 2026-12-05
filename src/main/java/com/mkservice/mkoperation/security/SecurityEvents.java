package com.mkservice.mkoperation.security;

import java.util.concurrent.atomic.AtomicLongArray;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Bounded aggregate signals: no username, IP, headers, URL, body or credentials. */
@Component
public final class SecurityEvents {
    public enum Event { LOGIN_REJECTED, REQUEST_THROTTLED, BODY_REJECTED, UPLOAD_BUSY, SESSION_CAPACITY }
    private static final AtomicLongArray COUNTS=new AtomicLongArray(Event.values().length);
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(SecurityEvents.class);
    public static void record(Event event){COUNTS.updateAndGet(event.ordinal(),value->value==Long.MAX_VALUE?value:value+1);}
    @Scheduled(fixedDelay=60000,initialDelay=60000)
    public void flush(){for(Event event:Event.values()){
        long count=COUNTS.getAndSet(event.ordinal(),0);
        if(count>0)LOG.warn("security_event={} count={}",event.name(),count);
    }}
}
