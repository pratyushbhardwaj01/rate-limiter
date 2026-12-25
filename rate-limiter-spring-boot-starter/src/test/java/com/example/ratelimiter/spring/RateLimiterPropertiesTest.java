package com.example.ratelimiter.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.example.ratelimiter.core.Algorithm;
import com.example.ratelimiter.core.RateLimitConfig;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class RateLimiterPropertiesTest {

    @Test
    void buildsEachAlgorithm() {
        assertThat(limiter(Algorithm.TOKEN_BUCKET, l -> {
            l.setCapacity(10L);
            l.setRefillTokens(2L);
            l.setRefillPeriod(Duration.ofSeconds(1));
        })).isEqualTo(new RateLimitConfig.TokenBucket(10, 2, Duration.ofSeconds(1)));
        assertThat(limiter(Algorithm.LEAKY_BUCKET, l -> {
            l.setCapacity(5L);
            l.setLeakPeriod(Duration.ofMillis(500));
        })).isEqualTo(new RateLimitConfig.LeakyBucket(5, 1, Duration.ofMillis(500)));
        assertThat(limiter(Algorithm.SLIDING_WINDOW_LOG, l -> {
            l.setLimit(5L);
            l.setWindow(Duration.ofMinutes(1));
        })).isEqualTo(new RateLimitConfig.SlidingWindowLog(5, Duration.ofMinutes(1)));
        assertThat(limiter(Algorithm.SLIDING_WINDOW_COUNTER, l -> {
            l.setLimit(100L);
            l.setWindow(Duration.ofMinutes(1));
        })).isEqualTo(new RateLimitConfig.SlidingWindowCounter(100, Duration.ofMinutes(1)));
    }

    @Test
    void reportsMissingProperty() {
        assertThatIllegalStateException()
                .isThrownBy(() -> limiter(Algorithm.TOKEN_BUCKET, l -> l.setCapacity(10L)))
                .withMessage("Missing required property 'ratelimiter.limiters.test.refill-period'");
        assertThatIllegalStateException()
                .isThrownBy(() -> new RateLimiterProperties.Limiter().toConfig("x"))
                .withMessageContaining("ratelimiter.limiters.x.algorithm");
    }

    @Test
    void reportsInvalidValue() {
        assertThatIllegalStateException()
                .isThrownBy(() -> limiter(Algorithm.SLIDING_WINDOW_LOG, l -> {
                    l.setLimit(0L);
                    l.setWindow(Duration.ofMinutes(1));
                }))
                .withMessageContaining("ratelimiter.limiters.test")
                .withMessageContaining("limit must be > 0");
    }

    private static RateLimitConfig limiter(Algorithm algorithm,
            java.util.function.Consumer<RateLimiterProperties.Limiter> setup) {
        RateLimiterProperties.Limiter limiter = new RateLimiterProperties.Limiter();
        limiter.setAlgorithm(algorithm);
        setup.accept(limiter);
        return limiter.toConfig("test");
    }
}
