package com.example.ratelimiter.redis;

import com.example.ratelimiter.core.RateLimitConfig.SlidingWindowCounter;
import java.util.List;

/** Approximate sliding window on Redis using two fixed-window counters. See {@code sliding_window_counter.lua}. */
public final class SlidingWindowCounterRateLimiter extends AbstractRedisRateLimiter<SlidingWindowCounter> {

    public SlidingWindowCounterRateLimiter(String name, SlidingWindowCounter config, RedisScriptExecutor executor,
            String keyPrefix) {
        super(name, config, executor, keyPrefix);
    }

    @Override
    protected RedisScript script() {
        return RedisScript.SLIDING_WINDOW_COUNTER;
    }

    @Override
    protected List<String> scriptArgs(int permits) {
        SlidingWindowCounter c = config();
        return List.of(Long.toString(c.limit()), micros(c.window()), Integer.toString(permits));
    }
}
