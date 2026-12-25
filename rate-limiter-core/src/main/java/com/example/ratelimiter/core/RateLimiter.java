package com.example.ratelimiter.core;

/**
 * A named rate limiter. Each distinct {@code key} (user, API key, IP, tenant, ...) gets its own independent quota.
 *
 * <p>Implementations must be thread-safe.
 */
public interface RateLimiter {

    /** The limiter's name (e.g. {@code "api"} or {@code "login"}). */
    String name();

    /** The configuration this limiter enforces. */
    RateLimitConfig config();

    /**
     * Tries to take {@code permits} from the quota of {@code key}.
     *
     * @throws IllegalArgumentException if the key is blank or {@code permits} is not in {@code [1, limit]}
     * @throws RateLimiterBackendException if the backing store failed (decorate with {@link FailSafeRateLimiter}
     *                                     to apply a {@link FailureMode} instead)
     */
    RateLimitResult tryAcquire(String key, int permits);

    /** Tries to take a single permit from the quota of {@code key}. */
    default RateLimitResult tryAcquire(String key) {
        return tryAcquire(key, 1);
    }

    /**
     * Like {@link #tryAcquire(String, int)} but throws {@link RateLimitExceededException} when rejected.
     */
    default RateLimitResult acquireOrThrow(String key, int permits) {
        RateLimitResult result = tryAcquire(key, permits);
        if (!result.allowed()) {
            throw new RateLimitExceededException(name(), key, result);
        }
        return result;
    }
}
