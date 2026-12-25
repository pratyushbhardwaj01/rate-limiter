package com.example.ratelimiter.core;

import java.time.Duration;
import java.util.Objects;

/**
 * The outcome of a {@link RateLimiter#tryAcquire} call.
 *
 * @param allowed    whether the request may proceed
 * @param limit      the configured limit (capacity) of the limiter
 * @param remaining  permits still available right after this decision
 * @param retryAfter how long to wait before the same request could succeed ({@link Duration#ZERO} when allowed)
 * @param resetAfter how long until the limiter is fully reset for this key (bucket full / window empty)
 * @param degraded   {@code true} when the decision came from the {@link FailureMode} because the backend failed
 */
public record RateLimitResult(
        boolean allowed,
        long limit,
        long remaining,
        Duration retryAfter,
        Duration resetAfter,
        boolean degraded) {

    public RateLimitResult {
        Objects.requireNonNull(retryAfter, "retryAfter");
        Objects.requireNonNull(resetAfter, "resetAfter");
        if (remaining < 0) {
            remaining = 0;
        }
    }

    public static RateLimitResult allowed(long limit, long remaining, Duration resetAfter) {
        return new RateLimitResult(true, limit, remaining, Duration.ZERO, resetAfter, false);
    }

    public static RateLimitResult rejected(long limit, long remaining, Duration retryAfter, Duration resetAfter) {
        return new RateLimitResult(false, limit, remaining, retryAfter, resetAfter, false);
    }

    /** Result used when the backend failed and the limiter is configured to fail open. */
    public static RateLimitResult failOpen(long limit) {
        return new RateLimitResult(true, limit, limit, Duration.ZERO, Duration.ZERO, true);
    }

    /** Result used when the backend failed and the limiter is configured to fail closed. */
    public static RateLimitResult failClosed(long limit, Duration retryAfter) {
        return new RateLimitResult(false, limit, 0, retryAfter, retryAfter, true);
    }
}
