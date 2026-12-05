package com.mkservice.mkoperation.security;

import com.mkservice.mkoperation.service.AccessRevokedEvent;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
public class SessionEvents {
    private final ConcurrentHashMap<UUID,CopyOnWriteArrayList<SseEmitter>> streams=new ConcurrentHashMap<>();
    public SseEmitter subscribe(UUID user){
        SseEmitter emitter=new SseEmitter(120000L);var list=streams.computeIfAbsent(user,k->new CopyOnWriteArrayList<>());
        if(list.size()>=8){complete(list.remove(0));}list.add(emitter);
        Runnable cleanup=()->{list.remove(emitter);if(list.isEmpty())streams.remove(user,list);};
        emitter.onCompletion(cleanup);emitter.onTimeout(()->{cleanup.run();complete(emitter);});emitter.onError(e->cleanup.run());
        try{emitter.send(SseEmitter.event().name("connected").data("ok"));}catch(IOException|IllegalStateException e){cleanup.run();complete(emitter);}
        return emitter;
    }
    @TransactionalEventListener
    public void revoked(AccessRevokedEvent event){var list=streams.remove(event.userId());if(list==null)return;for(var emitter:list){try{emitter.send(SseEmitter.event().name("access-revoked").data("logout"));}catch(IOException|IllegalStateException ignored){/* The client may already have disconnected. */}finally{complete(emitter);}}}
    private static void complete(SseEmitter emitter){try{emitter.complete();}catch(IllegalStateException ignored){/* Already completed by timeout or disconnect. */}}
}
