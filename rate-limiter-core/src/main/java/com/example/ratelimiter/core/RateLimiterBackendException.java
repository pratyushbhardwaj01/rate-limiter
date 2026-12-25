package com.example.ratelimiter.core;

/** The store behind a limiter (e.g. Redis) failed: connection refused, timeout, script error, ... */
public class RateLimiterBackendException extends RuntimeException {

    public RateLimiterBackendException(String message, Throwable cause) {
        super(message, cause);
    }
}
