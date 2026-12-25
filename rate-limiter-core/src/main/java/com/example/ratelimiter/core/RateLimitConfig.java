package com.example.ratelimiter.core;

import java.time.Duration;

/**
 * Immutable configuration of one limiter. Sealed so that factories can switch over every algorithm exhaustively.
 */
public sealed interface RateLimitConfig
        permits RateLimitConfig.TokenBucket, RateLimitConfig.LeakyBucket,
                RateLimitConfig.SlidingWindowLog, RateLimitConfig.SlidingWindowCounter {

    Algorithm algorithm();

    /** The maximum number of permits that can ever be granted at once (capacity or window limit). */
    long limit();

    /**
     * Token bucket: holds up to {@code capacity} tokens and adds {@code refillTokens} every {@code refillPeriod}
     * (continuously, not in steps).
     */
    record TokenBucket(long capacity, long refillTokens, Duration refillPeriod) implements RateLimitConfig {
        public TokenBucket {
            requirePositive(capacity, "capacity");
            requirePositive(refillTokens, "refillTokens");
            requirePositive(refillPeriod, "refillPeriod");
        }

        @Override public Algorithm algorithm() { return Algorithm.TOKEN_BUCKET; }
        @Override public long limit() { return capacity; }
    }

    /**
     * Leaky bucket (meter / drop mode): holds up to {@code capacity} units of "water", and {@code leakAmount}
     * units drain every {@code leakPeriod}. A request that would overflow the bucket is rejected.
     */
    record LeakyBucket(long capacity, long leakAmount, Duration leakPeriod) implements RateLimitConfig {
        public LeakyBucket {
            requirePositive(capacity, "capacity");
            requirePositive(leakAmount, "leakAmount");
            requirePositive(leakPeriod, "leakPeriod");
        }

        @Override public Algorithm algorithm() { return Algorithm.LEAKY_BUCKET; }
        @Override public long limit() { return capacity; }
    }

    /** Sliding window log: at most {@code limit} requests in any rolling {@code window}. Exact. */
    record SlidingWindowLog(long limit, Duration window) implements RateLimitConfig {
        public SlidingWindowLog {
            requirePositive(limit, "limit");
            requirePositive(window, "window");
        }

        @Override public Algorithm algorithm() { return Algorithm.SLIDING_WINDOW_LOG; }
    }

    /** Sliding window counter: approximately {@code limit} requests per rolling {@code window}. */
    record SlidingWindowCounter(long limit, Duration window) implements RateLimitConfig {
        public SlidingWindowCounter {
            requirePositive(limit, "limit");
            requirePositive(window, "window");
        }

        @Override public Algorithm algorithm() { return Algorithm.SLIDING_WINDOW_COUNTER; }
    }

    private static void requirePositive(long value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be > 0 but was " + value);
        }
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException(name + " must be a positive duration but was " + value);
        }
        if (value.toNanos() < 1_000) {
            throw new IllegalArgumentException(name + " must be at least 1 microsecond but was " + value);
        }
    }
}
