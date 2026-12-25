package com.example.ratelimiter.core;

/** What a limiter decides when its backing store (e.g. Redis) is unavailable. */
public enum FailureMode {
    /** Allow the request: an outage of the limiter must not take the application down. */
    OPEN,
    /** Reject the request: safer for security-sensitive limits such as logins or OTPs. */
    CLOSED
}
