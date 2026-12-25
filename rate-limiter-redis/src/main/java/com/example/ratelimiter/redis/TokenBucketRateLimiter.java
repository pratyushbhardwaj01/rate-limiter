package com.example.ratelimiter.redis;

import com.example.ratelimiter.core.RateLimitConfig.TokenBucket;
import java.util.List;

/** Token bucket on Redis: bursts up to capacity, steady refill. See {@code token_bucket.lua}. */
public final class TokenBucketRateLimiter extends AbstractRedisRateLimiter<TokenBucket> {

    public TokenBucketRateLimiter(String name, TokenBucket config, RedisScriptExecutor executor, String keyPrefix) {
        super(name, config, executor, keyPrefix);
    }

    @Override
    protected RedisScript script() {
        return RedisScript.TOKEN_BUCKET;
    }

    @Override
    protected List<String> scriptArgs(int permits) {
        TokenBucket c = config();
        return List.of(Long.toString(c.capacity()), Long.toString(c.refillTokens()), micros(c.refillPeriod()),
                Integer.toString(permits));
    }
}
