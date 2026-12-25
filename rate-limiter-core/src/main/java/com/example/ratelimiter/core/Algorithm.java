package com.example.ratelimiter.core;

/** The rate-limiting algorithms supported by this library. */
public enum Algorithm {
    /** Bucket refills at a steady rate; allows bursts up to capacity. */
    TOKEN_BUCKET,
    /** Bucket leaks at a constant rate; excess requests are dropped (meter style). */
    LEAKY_BUCKET,
    /** Exact rolling window that keeps one timestamp per accepted request. */
    SLIDING_WINDOW_LOG,
    /** Approximate rolling window using the current and previous fixed-window counters. */
    SLIDING_WINDOW_COUNTER
}
