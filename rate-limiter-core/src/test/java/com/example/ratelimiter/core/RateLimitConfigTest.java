package com.example.ratelimiter.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class RateLimitConfigTest {

    @Test
    void exposesAlgorithmAndLimit() {
        assertThat(new RateLimitConfig.TokenBucket(10, 1, Duration.ofSeconds(1)))
                .returns(Algorithm.TOKEN_BUCKET, RateLimitConfig::algorithm)
                .returns(10L, RateLimitConfig::limit);
        assertThat(new RateLimitConfig.LeakyBucket(5, 1, Duration.ofSeconds(1)))
                .returns(Algorithm.LEAKY_BUCKET, RateLimitConfig::algorithm)
                .returns(5L, RateLimitConfig::limit);
        assertThat(new RateLimitConfig.SlidingWindowLog(7, Duration.ofMinutes(1)))
                .returns(Algorithm.SLIDING_WINDOW_LOG, RateLimitConfig::algorithm)
                .returns(7L, RateLimitConfig::limit);
        assertThat(new RateLimitConfig.SlidingWindowCounter(100, Duration.ofMinutes(1)))
                .returns(Algorithm.SLIDING_WINDOW_COUNTER, RateLimitConfig::algorithm)
                .returns(100L, RateLimitConfig::limit);
    }

    @Test
    void rejectsNonPositiveValues() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RateLimitConfig.TokenBucket(0, 1, Duration.ofSeconds(1)))
                .withMessageContaining("capacity");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RateLimitConfig.TokenBucket(1, -1, Duration.ofSeconds(1)))
                .withMessageContaining("refillTokens");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RateLimitConfig.LeakyBucket(1, 1, Duration.ZERO))
                .withMessageContaining("leakPeriod");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RateLimitConfig.SlidingWindowLog(1, null))
                .withMessageContaining("window");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RateLimitConfig.SlidingWindowCounter(1, Duration.ofSeconds(-1)))
                .withMessageContaining("window");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RateLimitConfig.SlidingWindowCounter(1, Duration.ofNanos(10)))
                .withMessageContaining("microsecond");
    }
}
