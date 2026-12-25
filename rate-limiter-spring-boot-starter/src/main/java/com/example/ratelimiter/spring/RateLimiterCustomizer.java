package com.example.ratelimiter.spring;

import com.example.ratelimiter.core.RateLimiter;

/**
 * Decorates every limiter created from properties (after the fail-safe wrapper), e.g. to add metrics or logging.
 * Register as a bean; customizers are applied in {@link org.springframework.core.annotation.Order} order.
 */
@FunctionalInterface
public interface RateLimiterCustomizer {

    RateLimiter customize(RateLimiter limiter);
}
