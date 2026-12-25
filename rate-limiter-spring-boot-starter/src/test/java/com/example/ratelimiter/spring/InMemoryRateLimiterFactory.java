package com.example.ratelimiter.spring;

import com.example.ratelimiter.core.RateLimitConfig;
import com.example.ratelimiter.core.RateLimitResult;
import com.example.ratelimiter.core.RateLimiter;
import com.example.ratelimiter.core.RateLimiterFactory;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Test double: a fixed quota per key that never refills, plus a record of the keys used. */
class InMemoryRateLimiterFactory implements RateLimiterFactory {

    final Map<String, Long> usedByKey = new ConcurrentHashMap<>();

    @Override
    public RateLimiter create(String name, RateLimitConfig config) {
        return new RateLimiter() {
            @Override public String name() { return name; }
            @Override public RateLimitConfig config() { return config; }

            @Override
            public synchronized RateLimitResult tryAcquire(String key, int permits) {
                String id = name + ":" + key;
                long used = usedByKey.getOrDefault(id, 0L);
                if (used + permits > config.limit()) {
                    return RateLimitResult.rejected(config.limit(), config.limit() - used, Duration.ofSeconds(3),
                            Duration.ofSeconds(9));
                }
                usedByKey.put(id, used + permits);
                return RateLimitResult.allowed(config.limit(), config.limit() - used - permits, Duration.ofSeconds(9));
            }
        };
    }
}
