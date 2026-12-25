package com.example.ratelimiter.redis;

import com.example.ratelimiter.core.RateLimitConfig.LeakyBucket;
import java.util.List;

/** Leaky bucket (drop mode) on Redis: constant drain rate, overflow is rejected. See {@code leaky_bucket.lua}. */
public final class LeakyBucketRateLimiter extends AbstractRedisRateLimiter<LeakyBucket> {

    public LeakyBucketRateLimiter(String name, LeakyBucket config, RedisScriptExecutor executor, String keyPrefix) {
        super(name, config, executor, keyPrefix);
    }

    @Override
    protected RedisScript script() {
        return RedisScript.LEAKY_BUCKET;
    }

    @Override
    protected List<String> scriptArgs(int permits) {
        LeakyBucket c = config();
        return List.of(Long.toString(c.capacity()), Long.toString(c.leakAmount()), micros(c.leakPeriod()),
                Integer.toString(permits));
    }
}
