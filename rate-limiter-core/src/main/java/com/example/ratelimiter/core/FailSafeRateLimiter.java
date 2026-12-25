package com.example.ratelimiter.core;

import java.lang.System.Logger.Level;
import java.time.Duration;
import java.util.Objects;

/**
 * Decorator that applies a {@link FailureMode} when the delegate's backend fails, instead of propagating the error.
 */
public final class FailSafeRateLimiter implements RateLimiter {

    private static final System.Logger LOG = System.getLogger(FailSafeRateLimiter.class.getName());
    private static final Duration FAIL_CLOSED_RETRY_AFTER = Duration.ofSeconds(1);

    private final RateLimiter delegate;
    private final FailureMode failureMode;

    public FailSafeRateLimiter(RateLimiter delegate, FailureMode failureMode) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.failureMode = Objects.requireNonNull(failureMode, "failureMode");
    }

    @Override
    public String name() {
        return delegate.name();
    }

    @Override
    public RateLimitConfig config() {
        return delegate.config();
    }

    public FailureMode failureMode() {
        return failureMode;
    }

    @Override
    public RateLimitResult tryAcquire(String key, int permits) {
        try {
            return delegate.tryAcquire(key, permits);
        } catch (RateLimiterBackendException e) {
            LOG.log(Level.WARNING, () -> "Rate limiter '" + name() + "' backend failed; failing "
                    + failureMode.name().toLowerCase() + ": " + e.getMessage());
            long limit = config().limit();
            return failureMode == FailureMode.OPEN
                    ? RateLimitResult.failOpen(limit)
                    : RateLimitResult.failClosed(limit, FAIL_CLOSED_RETRY_AFTER);
        }
    }
}
