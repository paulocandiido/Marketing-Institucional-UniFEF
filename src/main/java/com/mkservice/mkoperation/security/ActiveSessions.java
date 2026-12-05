package com.mkservice.mkoperation.security;

import com.mkservice.mkoperation.service.AccessRevokedEvent;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionListener;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class ActiveSessions implements HttpSessionListener {
    private final Map<UUID, Map<String, HttpSession>> sessions = new HashMap<>();

    public void register(UUID userId, HttpSession session) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(session, "session must not be null");
        var evicted=new java.util.ArrayList<HttpSession>();
        synchronized(this){
        removeReferencesTo(session);
        try {
            // Invalidation can finish before a pending registration acquires this monitor.
            session.getCreationTime();
            var owned=sessions.computeIfAbsent(userId, ignored -> new java.util.LinkedHashMap<>());
            owned.put(session.getId(), session);
            while(owned.size()>5){var oldest=owned.entrySet().iterator();var entry=oldest.next();evicted.add(entry.getValue());oldest.remove();}
        } catch (IllegalStateException ignored) {
            // An invalidated session must never be registered again.
        }
        }
        // Listener callbacks can acquire this registry: invalidate outside the monitor.
        evicted.forEach(previous->{try{previous.invalidate();}catch(IllegalStateException ignored){/* Already closed. */}});
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void revoke(AccessRevokedEvent event) {
        Map<String, HttpSession> userSessions;
        synchronized (this) {
            userSessions = sessions.remove(event.userId());
        }
        if (userSessions != null) {
            // Container callbacks may acquire this registry while holding a session lock.
            // Never invalidate a session while holding the registry monitor.
            userSessions.values().forEach(session -> {
                try { session.invalidate(); } catch (IllegalStateException ignored) { /* Already closed. */ }
            });
        }
    }

    @Override
    public synchronized void sessionDestroyed(HttpSessionEvent event) {
        removeReferencesTo(event.getSession());
    }

    private void removeReferencesTo(HttpSession session) {
        Iterator<Map.Entry<UUID, Map<String, HttpSession>>> iterator = sessions.entrySet().iterator();
        while (iterator.hasNext()) {
            Map<String, HttpSession> userSessions = iterator.next().getValue();
            // Compare identity: both the owning user and session ID may change after login.
            userSessions.values().removeIf(registered -> registered == session);
            if (userSessions.isEmpty()) {
                iterator.remove();
            }
        }
    }
}
