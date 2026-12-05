package com.mkservice.mkoperation.security;

import java.time.Clock;
import java.util.HashMap;

/** Bounded token buckets; one short lock avoids oversubscription and unbounded key creation. */
public final class RequestBudget {
    private final int maximumKeys;
    private final double rate,burst;
    private final Clock clock;
    private final HashMap<String,Bucket> buckets=new HashMap<>();
    private long nextCleanup;
    public RequestBudget(int maximumKeys,double rate,double burst){this(maximumKeys,rate,burst,Clock.systemUTC());}
    RequestBudget(int maximumKeys,double rate,double burst,Clock clock){
        if(maximumKeys<1||rate<=0||burst<1)throw new IllegalArgumentException("Invalid request budget");
        this.maximumKeys=maximumKeys;this.rate=rate;this.burst=burst;this.clock=clock;
    }
    public synchronized boolean allow(String key){
        long now=clock.millis();
        if(now>=nextCleanup){buckets.entrySet().removeIf(e->now-e.getValue().updated>600_000);nextCleanup=now+60_000;}
        Bucket bucket=buckets.get(key);
        if(bucket==null){if(buckets.size()>=maximumKeys)return false;bucket=new Bucket(burst,now);buckets.put(key,bucket);}
        bucket.tokens=Math.min(burst,bucket.tokens+Math.max(0,now-bucket.updated)*rate/1000.0);bucket.updated=now;
        if(bucket.tokens<1)return false;bucket.tokens-=1;return true;
    }
    private static final class Bucket {double tokens;long updated;Bucket(double tokens,long updated){this.tokens=tokens;this.updated=updated;}}
}
