package com.example.ratelimiter.redis;

import com.example.ratelimiter.core.RateLimitConfig;
import com.example.ratelimiter.core.RateLimiter;
import com.example.ratelimiter.core.RateLimiterFactory;
import java.util.Objects;

/** Creates the Redis limiter matching each configuration type. */
public final class RedisRateLimiterFactory implements RateLimiterFactory {

    public static final String DEFAULT_KEY_PREFIX = "ratelimiter";

    private final RedisScriptExecutor executor;
    private final String keyPrefix;

    public RedisRateLimiterFactory(RedisScriptExecutor executor) {
        this(executor, DEFAULT_KEY_PREFIX);
    }

    public RedisRateLimiterFactory(RedisScriptExecutor executor, String keyPrefix) {
        this.executor = Objects.requireNonNull(executor, "executor");
        if (keyPrefix == null || keyPrefix.isBlank()) {
            throw new IllegalArgumentException("keyPrefix must not be blank");
        }
        this.keyPrefix = keyPrefix;
    }

    @Override
    public RateLimiter create(String name, RateLimitConfig config) {
        return switch (config) {
            case RateLimitConfig.TokenBucket c -> new TokenBucketRateLimiter(name, c, executor, keyPrefix);
            case RateLimitConfig.LeakyBucket c -> new LeakyBucketRateLimiter(name, c, executor, keyPrefix);
            case RateLimitConfig.SlidingWindowLog c -> new SlidingWindowLogRateLimiter(name, c, executor, keyPrefix);
            case RateLimitConfig.SlidingWindowCounter c ->
                    new SlidingWindowCounterRateLimiter(name, c, executor, keyPrefix);
        };
    }
}
