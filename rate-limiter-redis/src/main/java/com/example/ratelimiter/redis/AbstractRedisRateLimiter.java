package com.example.ratelimiter.redis;

import com.example.ratelimiter.core.RateLimitConfig;
import com.example.ratelimiter.core.RateLimitKeys;
import com.example.ratelimiter.core.RateLimitResult;
import com.example.ratelimiter.core.RateLimiter;
import com.example.ratelimiter.core.RateLimiterBackendException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Base class for Redis limiters: builds the Redis key, runs the algorithm's Lua script atomically and maps the
 * {@code {allowed, remaining, retryAfterMicros, resetMicros}} reply into a {@link RateLimitResult}.
 *
 * @param <C> the configuration type of the algorithm
 */
public abstract class AbstractRedisRateLimiter<C extends RateLimitConfig> implements RateLimiter {

    private final String name;
    private final C config;
    private final RedisScriptExecutor executor;
    private final String keyPrefix;

    protected AbstractRedisRateLimiter(String name, C config, RedisScriptExecutor executor, String keyPrefix) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Rate limiter name must not be blank");
        }
        this.name = name;
        this.config = Objects.requireNonNull(config, "config");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.keyPrefix = Objects.requireNonNull(keyPrefix, "keyPrefix");
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public C config() {
        return config;
    }

    /** The Lua script implementing this algorithm. */
    protected abstract RedisScript script();

    /** The script arguments for one call. */
    protected abstract List<String> scriptArgs(int permits);

    @Override
    public RateLimitResult tryAcquire(String key, int permits) {
        if (permits < 1 || permits > config.limit()) {
            throw new IllegalArgumentException(
                    "permits must be between 1 and " + config.limit() + " but was " + permits);
        }
        String redisKey = redisKey(key);
        List<Long> reply;
        try {
            reply = executor.execute(script(), List.of(redisKey), scriptArgs(permits));
        } catch (RuntimeException e) {
            throw new RateLimiterBackendException(
                    "Redis call failed for rate limiter '" + name + "': " + e.getMessage(), e);
        }
        if (reply == null || reply.size() != 4) {
            throw new RateLimiterBackendException("Unexpected reply from script " + script().name() + ": " + reply,
                    null);
        }
        boolean allowed = reply.get(0) == 1L;
        long remaining = reply.get(1);
        Duration retryAfter = micros(reply.get(2));
        Duration resetAfter = micros(reply.get(3));
        return allowed
                ? RateLimitResult.allowed(config.limit(), remaining, resetAfter)
                : RateLimitResult.rejected(config.limit(), remaining, retryAfter, resetAfter);
    }

    /**
     * {@code <prefix>:{<limiterName>:<key>}}. The braces are a Redis Cluster hash tag, so all data for one client of
     * one limiter lives on the same node.
     */
    public String redisKey(String key) {
        return keyPrefix + ":{" + name + ":" + RateLimitKeys.normalize(key) + "}";
    }

    protected static String micros(Duration duration) {
        return Long.toString(duration.toNanos() / 1_000);
    }

    private static Duration micros(long value) {
        return Duration.ofNanos(Math.max(0, value) * 1_000);
    }
}
