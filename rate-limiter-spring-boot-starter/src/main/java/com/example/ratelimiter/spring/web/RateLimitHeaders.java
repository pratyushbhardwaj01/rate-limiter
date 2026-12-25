package com.example.ratelimiter.spring.web;

import com.example.ratelimiter.core.RateLimitResult;
import java.time.Duration;
import java.util.function.BiConsumer;

/** The HTTP headers describing a rate-limit decision. */
public final class RateLimitHeaders {

    public static final String LIMIT = "X-RateLimit-Limit";
    public static final String REMAINING = "X-RateLimit-Remaining";
    public static final String RESET = "X-RateLimit-Reset";
    public static final String RETRY_AFTER = "Retry-After";

    private RateLimitHeaders() {
    }

    /** Writes the headers; times are whole seconds, rounded up. */
    public static void write(RateLimitResult result, BiConsumer<String, String> header) {
        header.accept(LIMIT, Long.toString(result.limit()));
        header.accept(REMAINING, Long.toString(result.remaining()));
        header.accept(RESET, Long.toString(seconds(result.resetAfter())));
        if (!result.allowed()) {
            header.accept(RETRY_AFTER, Long.toString(Math.max(1, seconds(result.retryAfter()))));
        }
    }

    static long seconds(Duration duration) {
        long millis = duration.toMillis();
        return (millis + 999) / 1000;
    }
}
