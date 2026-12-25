package com.example.ratelimiter.core;

import java.time.Duration;
import java.util.function.BiFunction;

/** Simple in-test fakes. */
final class TestLimiters {

    static final RateLimitConfig CONFIG = new RateLimitConfig.SlidingWindowLog(10, Duration.ofSeconds(1));

    private TestLimiters() {
    }

    static RateLimiter of(String name, BiFunction<String, Integer, RateLimitResult> behaviour) {
        return new RateLimiter() {
            @Override public String name() { return name; }
            @Override public RateLimitConfig config() { return CONFIG; }
            @Override public RateLimitResult tryAcquire(String key, int permits) {
                return behaviour.apply(key, permits);
            }
        };
    }

    static RateLimiter failing(String name) {
        return of(name, (k, p) -> {
            throw new RateLimiterBackendException("connection refused", new RuntimeException("boom"));
        });
    }
}
