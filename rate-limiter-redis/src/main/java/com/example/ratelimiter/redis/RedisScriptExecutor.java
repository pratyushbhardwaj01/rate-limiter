package com.example.ratelimiter.redis;

import java.util.List;

/**
 * Runs a rate-limit Lua script and returns its integer array reply.
 *
 * <p>Implementations should use {@code EVALSHA} and fall back to {@code EVAL} on {@code NOSCRIPT} (for example
 * after Redis restarted and lost its script cache). Any failure may be thrown as-is; limiters wrap it into a
 * {@link com.example.ratelimiter.core.RateLimiterBackendException}.
 */
@FunctionalInterface
public interface RedisScriptExecutor {

    List<Long> execute(RedisScript script, List<String> keys, List<String> args);
}
