package com.example.ratelimiter.redis;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ratelimiter.core.RateLimitConfig;
import com.example.ratelimiter.core.RateLimitResult;
import com.example.ratelimiter.core.RateLimiter;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class SlidingWindowCounterRateLimiterIT extends RedisIntegrationTest {

    @Test
    void enforcesLimitWithinWindow() {
        RateLimiter limiter = limiter(new RateLimitConfig.SlidingWindowCounter(4, Duration.ofHours(1)));

        for (int i = 0; i < 4; i++) {
            assertThat(limiter.tryAcquire("alice").allowed()).isTrue();
        }
        RateLimitResult rejected = limiter.tryAcquire("alice");

        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.remaining()).isZero();
        assertThat(rejected.retryAfter()).isPositive().isLessThanOrEqualTo(Duration.ofHours(2));
    }

    @Test
    void weightsThePreviousWindow() {
        // Hand-craft state: previous window had 10 requests, current window none, limit 10.
        Duration window = Duration.ofSeconds(10);
        RateLimiter limiter = limiter(new RateLimitConfig.SlidingWindowCounter(10, window));
        long windowMicros = window.toNanos() / 1_000;
        long nowMicros = redisTimeMicros();
        if (nowMicros % windowMicros > windowMicros * 9 / 10) {
            // Too close to a window boundary: wait for the next window so the test stays deterministic.
            sleep((windowMicros - nowMicros % windowMicros) / 1_000 + 20);
            nowMicros = redisTimeMicros();
        }
        long index = nowMicros / windowMicros;
        double elapsedShare = (double) (nowMicros - index * windowMicros) / windowMicros;
        String key = redisKey(limiter, "bob");
        redis.hset(key, java.util.Map.of("w", Long.toString(index - 1), "c", "10", "p", "0"));

        RateLimitResult first = limiter.tryAcquire("bob");

        // estimate = 10 * (1 - elapsedShare); room for requests opens as the previous window slides out.
        long expectedRemainingBefore = (long) Math.floor(10 - 10 * (1 - elapsedShare));
        if (expectedRemainingBefore >= 1) {
            assertThat(first.allowed()).isTrue();
        } else {
            assertThat(first.allowed()).isFalse();
            assertThat(first.retryAfter()).isPositive().isLessThanOrEqualTo(window);
        }
        assertThat(redis.hget(key, "p")).isEqualTo("10");
        assertThat(redis.hget(key, "w")).isEqualTo(Long.toString(index));
    }

    @Test
    void allowsAgainAfterRetryAfter() {
        RateLimiter limiter = limiter(new RateLimitConfig.SlidingWindowCounter(3, Duration.ofMillis(300)));
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire("carol");
        }
        RateLimitResult rejected = limiter.tryAcquire("carol");
        assertThat(rejected.allowed()).isFalse();

        sleep(rejected.retryAfter().toMillis() + 30);

        assertThat(limiter.tryAcquire("carol").allowed()).isTrue();
    }

    @Test
    void fullyResetsAfterTwoWindows() {
        RateLimiter limiter = limiter(new RateLimitConfig.SlidingWindowCounter(2, Duration.ofMillis(200)));
        limiter.tryAcquire("dave", 2);
        assertThat(limiter.tryAcquire("dave").allowed()).isFalse();

        sleep(450);

        assertThat(limiter.tryAcquire("dave", 2).allowed()).isTrue();
    }

    @Test
    void usesSingleExpiringHashKey() {
        RateLimiter limiter = limiter(new RateLimitConfig.SlidingWindowCounter(5, Duration.ofSeconds(1)));
        limiter.tryAcquire("erin");

        String key = redisKey(limiter, "erin");
        assertThat(redis.hgetall(key)).containsKeys("w", "c", "p");
        assertThat(redis.pttl(key)).isBetween(2_000L, 3_000L);
    }

    private long redisTimeMicros() {
        var time = redis.time();
        return Long.parseLong(time.get(0)) * 1_000_000 + Long.parseLong(time.get(1));
    }
}
