package com.example.ratelimiter.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class FailSafeRateLimiterTest {

    @Test
    void passesThroughWhenBackendIsHealthy() {
        RateLimitResult rejected = RateLimitResult.rejected(10, 0, Duration.ofSeconds(2), Duration.ofSeconds(5));
        RateLimiter limiter = new FailSafeRateLimiter(TestLimiters.of("api", (k, p) -> rejected), FailureMode.OPEN);

        assertThat(limiter.tryAcquire("u1")).isSameAs(rejected);
        assertThat(limiter.name()).isEqualTo("api");
        assertThat(limiter.config()).isEqualTo(TestLimiters.CONFIG);
    }

    @Test
    void failOpenAllowsAndMarksDegraded() {
        RateLimiter limiter = new FailSafeRateLimiter(TestLimiters.failing("api"), FailureMode.OPEN);

        RateLimitResult result = limiter.tryAcquire("u1");

        assertThat(result.allowed()).isTrue();
        assertThat(result.degraded()).isTrue();
        assertThat(result.limit()).isEqualTo(10);
    }

    @Test
    void failClosedRejectsAndMarksDegraded() {
        RateLimiter limiter = new FailSafeRateLimiter(TestLimiters.failing("login"), FailureMode.CLOSED);

        RateLimitResult result = limiter.tryAcquire("u1");

        assertThat(result.allowed()).isFalse();
        assertThat(result.degraded()).isTrue();
        assertThat(result.retryAfter()).isPositive();
    }

    @Test
    void doesNotSwallowProgrammingErrors() {
        RateLimiter limiter = new FailSafeRateLimiter(TestLimiters.of("api", (k, p) -> {
            throw new IllegalArgumentException("bad permits");
        }), FailureMode.OPEN);

        assertThatIllegalArgumentException().isThrownBy(() -> limiter.tryAcquire("u1", 99));
    }
}
