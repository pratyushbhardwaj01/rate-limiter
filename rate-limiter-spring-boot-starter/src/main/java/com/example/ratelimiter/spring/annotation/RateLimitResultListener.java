package com.example.ratelimiter.spring.annotation;

import com.example.ratelimiter.core.RateLimitResult;

/** Notified with the most restrictive result after all limits of a call passed (e.g. to write response headers). */
@FunctionalInterface
public interface RateLimitResultListener {

    void onAllowed(RateLimitResult result);
}
