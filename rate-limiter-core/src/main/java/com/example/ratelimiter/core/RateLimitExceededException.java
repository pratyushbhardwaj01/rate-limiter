package com.example.ratelimiter.core;

/** Thrown when a request exceeds its rate limit. Carries the full {@link RateLimitResult} for response headers. */
public class RateLimitExceededException extends RuntimeException {

    private final String limiterName;
    private final transient RateLimitResult result;

    public RateLimitExceededException(String limiterName, String key, RateLimitResult result) {
        super("Rate limit '" + limiterName + "' exceeded; retry after " + result.retryAfter().toMillis() + " ms");
        this.limiterName = limiterName;
        this.result = result;
    }

    public String limiterName() {
        return limiterName;
    }

    public RateLimitResult result() {
        return result;
    }
}
