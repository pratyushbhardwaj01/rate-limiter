package com.example.ratelimiter.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.example.ratelimiter.core.RateLimitConfig;
import com.example.ratelimiter.core.RateLimitResult;
import com.example.ratelimiter.core.RateLimiter;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class TokenBucketRateLimiterIT extends RedisIntegrationTest {

    @Test
    void allowsBurstUpToCapacityThenRejects() {
        RateLimiter limiter = limiter(new RateLimitConfig.TokenBucket(5, 1, Duration.ofSeconds(10)));

        for (int expectedRemaining = 4; expectedRemaining >= 0; expectedRemaining--) {
            RateLimitResult result = limiter.tryAcquire("alice");
            assertThat(result.allowed()).isTrue();
            assertThat(result.remaining()).isEqualTo(expectedRemaining);
            assertThat(result.limit()).isEqualTo(5);
        }

        RateLimitResult rejected = limiter.tryAcquire("alice");
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.remaining()).isZero();
        // One token refills every 10s.
        assertThat(rejected.retryAfter()).isBetween(Duration.ofSeconds(9), Duration.ofSeconds(10));
        assertThat(rejected.resetAfter()).isBetween(Duration.ofSeconds(49), Duration.ofSeconds(50));
    }

    @Test
    void refillsOverTime() {
        // 1 token every 200 ms.
        RateLimiter limiter = limiter(new RateLimitConfig.TokenBucket(2, 1, Duration.ofMillis(200)));
        assertThat(limiter.tryAcquire("bob").allowed()).isTrue();
        assertThat(limiter.tryAcquire("bob").allowed()).isTrue();
        RateLimitResult rejected = limiter.tryAcquire("bob");
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.retryAfter()).isLessThanOrEqualTo(Duration.ofMillis(200));

        sleep(rejected.retryAfter().toMillis() + 30);

        assertThat(limiter.tryAcquire("bob").allowed()).isTrue();
        assertThat(limiter.tryAcquire("bob").allowed()).isFalse();
    }

    @Test
    void consumesMultiplePermits() {
        RateLimiter limiter = limiter(new RateLimitConfig.TokenBucket(10, 1, Duration.ofMinutes(1)));

        assertThat(limiter.tryAcquire("carol", 7).remaining()).isEqualTo(3);
        RateLimitResult rejected = limiter.tryAcquire("carol", 4);
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.remaining()).isEqualTo(3); // a rejected request consumes nothing
        assertThat(limiter.tryAcquire("carol", 3).allowed()).isTrue();
    }

    @Test
    void rejectsInvalidPermitsWithoutCallingRedis() {
        RateLimiter limiter = limiter(new RateLimitConfig.TokenBucket(3, 1, Duration.ofSeconds(1)));

        assertThatIllegalArgumentException().isThrownBy(() -> limiter.tryAcquire("dave", 0));
        assertThatIllegalArgumentException().isThrownBy(() -> limiter.tryAcquire("dave", 4));
    }

    @Test
    void storesStateInExpiringHash() {
        RateLimiter limiter = limiter(new RateLimitConfig.TokenBucket(5, 1, Duration.ofSeconds(1)));
        limiter.tryAcquire("erin");

        String key = redisKey(limiter, "erin");
        assertThat(key).isEqualTo(prefix + ":{it:erin}");
        assertThat(redis.type(key)).isEqualTo("hash");
        assertThat(redis.hgetall(key)).containsKeys("tokens", "ts");
        // ~1s until full + 1s safety margin.
        assertThat(redis.pttl(key)).isBetween(1_000L, 2_100L);
    }
}
