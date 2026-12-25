package com.example.ratelimiter.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

    @Test
    void acquireOrThrowThrowsWithResultWhenRejected() {
        RateLimitResult rejected = RateLimitResult.rejected(10, 0, Duration.ofMillis(1500), Duration.ofSeconds(5));
        RateLimiter limiter = TestLimiters.of("api", (k, p) -> rejected);

        assertThatExceptionOfType(RateLimitExceededException.class)
                .isThrownBy(() -> limiter.acquireOrThrow("u1", 1))
                .satisfies(e -> {
                    assertThat(e.limiterName()).isEqualTo("api");
                    assertThat(e.result()).isSameAs(rejected);
                });
    }

    @Test
    void acquireOrThrowReturnsResultWhenAllowed() {
        RateLimitResult allowed = RateLimitResult.allowed(10, 9, Duration.ofSeconds(1));
        RateLimiter limiter = TestLimiters.of("api", (k, p) -> allowed);

        assertThat(limiter.acquireOrThrow("u1", 1)).isSameAs(allowed);
        assertThat(limiter.tryAcquire("u1")).isSameAs(allowed);
    }
}
