package com.mkservice.mkoperation.security;

import com.mkservice.mkoperation.domain.UsernamePolicy;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class LoginAttemptLimiter {
    private static final long WINDOW = Duration.ofMinutes(5).toMillis();
    private static final int LIMIT = 10;
    private static final int MAX_KEYS = 10_000;
    private final ConcurrentHashMap<String, AttemptWindow> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginAttemptLimiter() { this(Clock.systemUTC()); }
    LoginAttemptLimiter(Clock clock) { this.clock = clock; }

    public synchronized boolean allow(String address, String username) {
        long now = clock.millis();
        if (attempts.size() >= MAX_KEYS) {
            attempts.entrySet().removeIf(entry -> now - entry.getValue().startedAt() >= WINDOW);
            if (attempts.size() >= MAX_KEYS) { return false; }
        }
        String account = UsernamePolicy.normalize(username);
        if (account.length() > 100) { return false; }
        return consume("ip:" + address, now) && consume("user:" + account, now);
    }

    /** Failed attempts affect the account; successful logins and the MFA challenge do not. */
    public synchronized boolean allowLogin(String address,String username,String verifiedDevice){
        long now=clock.millis();
        if(attempts.size()>=MAX_KEYS){attempts.entrySet().removeIf(e->now-e.getValue().startedAt()>=WINDOW);if(attempts.size()>=MAX_KEYS)return false;}
        String account=UsernamePolicy.normalize(username);if(account.length()>100)return false;
        if(!consumeWithLimit("login-ip:"+address,now,100))return false;
        return available(verifiedDevice==null?"user:"+account:"device:"+verifiedDevice,now);
    }
    public synchronized void loginFailed(String username,String verifiedDevice){
        long now=clock.millis();if(attempts.size()>=MAX_KEYS)return;
        consume("user:"+UsernamePolicy.normalize(username),now);
        if(verifiedDevice!=null)consume("device:"+verifiedDevice,now);
    }
    public synchronized void loginSucceeded(String username){attempts.remove("user:"+UsernamePolicy.normalize(username));}
    public boolean allowSensitive(String scope,java.util.UUID user){return allow("sensitive:"+scope+":"+user,"sensitive:"+scope+":"+user);}
    private boolean available(String key,long now){var window=attempts.get(key);return window==null||now-window.startedAt()>=WINDOW||window.count()<LIMIT;}
    private boolean consumeWithLimit(String key,long now,int limit){var window=attempts.compute(key,(ignored,old)->old==null||now-old.startedAt()>=WINDOW?new AttemptWindow(now,1):new AttemptWindow(old.startedAt(),Math.min(old.count()+1,limit+1)));return window.count()<=limit;}

    private boolean consume(String key, long now) {
        var current = attempts.compute(key, (ignored, previous) ->
                previous == null || now - previous.startedAt() >= WINDOW
                        ? new AttemptWindow(now, 1)
                        : new AttemptWindow(previous.startedAt(), Math.min(previous.count() + 1, LIMIT + 1)));
        return current.count() <= LIMIT;
    }
    private record AttemptWindow(long startedAt, int count) { }
}
