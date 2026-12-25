package com.example.ratelimiter.redis;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ratelimiter.core.RateLimitConfig;
import com.example.ratelimiter.core.RateLimitResult;
import com.example.ratelimiter.core.RateLimiter;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class LeakyBucketRateLimiterIT extends RedisIntegrationTest {

    @Test
    void acceptsUntilFullThenDrops() {
        RateLimiter limiter = limiter(new RateLimitConfig.LeakyBucket(3, 1, Duration.ofSeconds(10)));

        assertThat(limiter.tryAcquire("alice").remaining()).isEqualTo(2);
        assertThat(limiter.tryAcquire("alice").remaining()).isEqualTo(1);
        assertThat(limiter.tryAcquire("alice").remaining()).isZero();

        RateLimitResult rejected = limiter.tryAcquire("alice");
        assertThat(rejected.allowed()).isFalse();
        // One unit leaks every 10s, so room for one more request appears after ~10s.
        assertThat(rejected.retryAfter()).isBetween(Duration.ofSeconds(9), Duration.ofSeconds(10));
        // Empty after ~30s.
        assertThat(rejected.resetAfter()).isBetween(Duration.ofSeconds(29), Duration.ofSeconds(30));
    }

    @Test
    void leaksAtConstantRate() {
        // Leaks 1 unit every 200 ms.
        RateLimiter limiter = limiter(new RateLimitConfig.LeakyBucket(2, 1, Duration.ofMillis(200)));
        assertThat(limiter.tryAcquire("bob").allowed()).isTrue();
        assertThat(limiter.tryAcquire("bob").allowed()).isTrue();
        RateLimitResult rejected = limiter.tryAcquire("bob");
        assertThat(rejected.allowed()).isFalse();

        sleep(rejected.retryAfter().toMillis() + 30);

        assertThat(limiter.tryAcquire("bob").allowed()).isTrue();
        assertThat(limiter.tryAcquire("bob").allowed()).isFalse();
    }

    @Test
    void storesStateInExpiringHash() {
        RateLimiter limiter = limiter(new RateLimitConfig.LeakyBucket(5, 1, Duration.ofSeconds(1)));
        limiter.tryAcquire("carol", 2);

        String key = redisKey(limiter, "carol");
        assertThat(redis.hgetall(key)).containsKeys("water", "ts");
        // ~2s until empty + 1s margin.
        assertThat(redis.pttl(key)).isBetween(2_000L, 3_100L);
    }
}
