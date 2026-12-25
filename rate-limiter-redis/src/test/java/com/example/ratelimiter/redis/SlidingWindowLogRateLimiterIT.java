package com.example.ratelimiter.redis;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ratelimiter.core.RateLimitConfig;
import com.example.ratelimiter.core.RateLimitResult;
import com.example.ratelimiter.core.RateLimiter;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class SlidingWindowLogRateLimiterIT extends RedisIntegrationTest {

    @Test
    void enforcesExactLimitWithinWindow() {
        RateLimiter limiter = limiter(new RateLimitConfig.SlidingWindowLog(3, Duration.ofMinutes(1)));

        assertThat(limiter.tryAcquire("alice").remaining()).isEqualTo(2);
        assertThat(limiter.tryAcquire("alice").remaining()).isEqualTo(1);
        assertThat(limiter.tryAcquire("alice").remaining()).isZero();

        RateLimitResult rejected = limiter.tryAcquire("alice");
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.retryAfter()).isBetween(Duration.ofSeconds(59), Duration.ofMinutes(1));
        // Rejected requests are not recorded.
        assertThat(redis.zcard(redisKey(limiter, "alice"))).isEqualTo(3);
    }

    @Test
    void oldEntriesSlideOutOfTheWindow() {
        RateLimiter limiter = limiter(new RateLimitConfig.SlidingWindowLog(2, Duration.ofMillis(600)));
        assertThat(limiter.tryAcquire("bob").allowed()).isTrue();   // t = 0
        sleep(300);
        assertThat(limiter.tryAcquire("bob").allowed()).isTrue();   // t = 300
        RateLimitResult rejected = limiter.tryAcquire("bob");
        assertThat(rejected.allowed()).isFalse();
        // Must wait for the first entry (t = 0) to leave the window at t = 600.
        assertThat(rejected.retryAfter()).isBetween(Duration.ofMillis(200), Duration.ofMillis(310));

        sleep(rejected.retryAfter().toMillis() + 30);               // t ~ 630

        assertThat(limiter.tryAcquire("bob").allowed()).isTrue();
        assertThat(limiter.tryAcquire("bob").allowed()).isFalse();  // the t = 300 entry is still inside
    }

    @Test
    void multiplePermitsAreRecordedIndividually() {
        RateLimiter limiter = limiter(new RateLimitConfig.SlidingWindowLog(5, Duration.ofMinutes(1)));

        assertThat(limiter.tryAcquire("carol", 3).remaining()).isEqualTo(2);
        assertThat(redis.zcard(redisKey(limiter, "carol"))).isEqualTo(3);
        assertThat(limiter.tryAcquire("carol", 3).allowed()).isFalse();
        assertThat(limiter.tryAcquire("carol", 2).allowed()).isTrue();
    }

    @Test
    void keyExpiresAfterWindow() {
        RateLimiter limiter = limiter(new RateLimitConfig.SlidingWindowLog(5, Duration.ofSeconds(2)));
        limiter.tryAcquire("dave");

        assertThat(redis.pttl(redisKey(limiter, "dave"))).isBetween(2_000L, 3_000L);
    }
}
