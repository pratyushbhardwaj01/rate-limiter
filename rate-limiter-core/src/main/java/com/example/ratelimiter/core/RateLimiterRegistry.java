package com.example.ratelimiter.core;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Holds limiters by name. Thread-safe. */
public final class RateLimiterRegistry {

    private final Map<String, RateLimiter> limiters = new ConcurrentHashMap<>();

    /** Registers a limiter under its {@link RateLimiter#name()}. */
    public RateLimiter register(RateLimiter limiter) {
        RateLimiter existing = limiters.putIfAbsent(limiter.name(), limiter);
        if (existing != null) {
            throw new IllegalStateException("A rate limiter named '" + limiter.name() + "' is already registered");
        }
        return limiter;
    }

    /** Returns the limiter with this name, or throws if none is registered. */
    public RateLimiter get(String name) {
        return find(name).orElseThrow(() -> new IllegalArgumentException(
                "No rate limiter named '" + name + "'. Known limiters: " + names()));
    }

    public Optional<RateLimiter> find(String name) {
        return Optional.ofNullable(limiters.get(name));
    }

    public Set<String> names() {
        return Collections.unmodifiableSet(limiters.keySet());
    }
}
