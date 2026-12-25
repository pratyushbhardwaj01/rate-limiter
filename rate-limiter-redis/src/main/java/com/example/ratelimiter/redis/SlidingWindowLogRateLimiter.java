package com.example.ratelimiter.redis;

import com.example.ratelimiter.core.RateLimitConfig.SlidingWindowLog;
import java.util.List;
import java.util.UUID;

/** Exact sliding window on Redis using a sorted set of timestamps. See {@code sliding_window_log.lua}. */
public final class SlidingWindowLogRateLimiter extends AbstractRedisRateLimiter<SlidingWindowLog> {

    public SlidingWindowLogRateLimiter(String name, SlidingWindowLog config, RedisScriptExecutor executor,
            String keyPrefix) {
        super(name, config, executor, keyPrefix);
    }

    @Override
    protected RedisScript script() {
        return RedisScript.SLIDING_WINDOW_LOG;
    }

    @Override
    protected List<String> scriptArgs(int permits) {
        SlidingWindowLog c = config();
        return List.of(Long.toString(c.limit()), micros(c.window()), Integer.toString(permits),
                UUID.randomUUID().toString());
    }
}
