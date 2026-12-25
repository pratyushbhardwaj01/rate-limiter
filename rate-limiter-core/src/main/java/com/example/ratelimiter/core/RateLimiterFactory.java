package com.example.ratelimiter.core;

/** SPI implemented by storage modules (e.g. Redis) to create limiters for a configuration. */
@FunctionalInterface
public interface RateLimiterFactory {

    RateLimiter create(String name, RateLimitConfig config);
}
