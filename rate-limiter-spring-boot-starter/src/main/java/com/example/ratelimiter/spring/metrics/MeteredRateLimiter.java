package com.example.ratelimiter.spring.metrics;

import com.example.ratelimiter.core.RateLimitConfig;
import com.example.ratelimiter.core.RateLimitResult;
import com.example.ratelimiter.core.RateLimiter;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Records {@code ratelimiter.requests{limiter, algorithm, outcome=allowed|rejected|error}} and
 * {@code ratelimiter.latency{limiter, algorithm}}. {@code error} counts decisions made by the failure mode because
 * the backend was unavailable.
 */
public final class MeteredRateLimiter implements RateLimiter {

    public static final String REQUESTS = "ratelimiter.requests";
    public static final String LATENCY = "ratelimiter.latency";

    private final RateLimiter delegate;
    private final Counter allowed;
    private final Counter rejected;
    private final Counter error;
    private final Timer latency;

    public MeteredRateLimiter(RateLimiter delegate, MeterRegistry registry) {
        this.delegate = delegate;
        String algorithm = delegate.config().algorithm().name();
        this.allowed = counter(registry, delegate.name(), algorithm, "allowed");
        this.rejected = counter(registry, delegate.name(), algorithm, "rejected");
        this.error = counter(registry, delegate.name(), algorithm, "error");
        this.latency = Timer.builder(LATENCY)
                .description("Time taken to make a rate-limit decision")
                .tag("limiter", delegate.name())
                .tag("algorithm", algorithm)
                .register(registry);
    }

    private static Counter counter(MeterRegistry registry, String limiter, String algorithm, String outcome) {
        return Counter.builder(REQUESTS)
                .description("Rate-limit decisions")
                .tag("limiter", limiter)
                .tag("algorithm", algorithm)
                .tag("outcome", outcome)
                .register(registry);
    }

    @Override
    public String name() {
        return delegate.name();
    }

    @Override
    public RateLimitConfig config() {
        return delegate.config();
    }

    @Override
    public RateLimitResult tryAcquire(String key, int permits) {
        RateLimitResult result = latency.record(() -> delegate.tryAcquire(key, permits));
        if (result.degraded()) {
            error.increment();
        } else if (result.allowed()) {
            allowed.increment();
        } else {
            rejected.increment();
        }
        return result;
    }
}
