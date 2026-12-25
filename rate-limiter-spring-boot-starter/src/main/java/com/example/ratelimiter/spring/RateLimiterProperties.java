package com.example.ratelimiter.spring;

import com.example.ratelimiter.core.Algorithm;
import com.example.ratelimiter.core.FailureMode;
import com.example.ratelimiter.core.RateLimitConfig;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Rate limiter settings, e.g.
 * <pre>
 * ratelimiter:
 *   failure-mode: open
 *   limiters:
 *     api:
 *       algorithm: token-bucket
 *       capacity: 10
 *       refill-tokens: 1
 *       refill-period: 1s
 *     login:
 *       algorithm: sliding-window-log
 *       limit: 5
 *       window: 1m
 *       failure-mode: closed
 * </pre>
 */
@ConfigurationProperties("ratelimiter")
public class RateLimiterProperties {

    /** Whether rate limiting is enabled. */
    private boolean enabled = true;

    /** Prefix of every Redis key written by the rate limiters. */
    private String keyPrefix = "ratelimiter";

    /** Default behaviour when Redis is unavailable: OPEN allows requests, CLOSED rejects them. */
    private FailureMode failureMode = FailureMode.OPEN;

    /** Web integration settings. */
    private final Web web = new Web();

    /** Named limiters. */
    private Map<String, Limiter> limiters = new LinkedHashMap<>();

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getKeyPrefix() { return keyPrefix; }
    public void setKeyPrefix(String keyPrefix) { this.keyPrefix = keyPrefix; }
    public FailureMode getFailureMode() { return failureMode; }
    public void setFailureMode(FailureMode failureMode) { this.failureMode = failureMode; }
    public Web getWeb() { return web; }
    public Map<String, Limiter> getLimiters() { return limiters; }
    public void setLimiters(Map<String, Limiter> limiters) { this.limiters = limiters; }

    public static class Web {

        /** Header read by the HeaderKeyResolver (API key of the client). */
        private String apiKeyHeader = "X-API-Key";

        /**
         * Whether the IP key resolver trusts the first X-Forwarded-For entry. Only enable behind a proxy that
         * overwrites this header, otherwise clients can spoof their IP. Prefer server.forward-headers-strategy.
         */
        private boolean trustForwardedFor = false;

        /** Whether to add X-RateLimit-* headers to successful responses too. */
        private boolean headersOnSuccess = true;

        public String getApiKeyHeader() { return apiKeyHeader; }
        public void setApiKeyHeader(String apiKeyHeader) { this.apiKeyHeader = apiKeyHeader; }
        public boolean isTrustForwardedFor() { return trustForwardedFor; }
        public void setTrustForwardedFor(boolean trustForwardedFor) { this.trustForwardedFor = trustForwardedFor; }
        public boolean isHeadersOnSuccess() { return headersOnSuccess; }
        public void setHeadersOnSuccess(boolean headersOnSuccess) { this.headersOnSuccess = headersOnSuccess; }
    }

    public static class Limiter {

        /** The algorithm: token-bucket, leaky-bucket, sliding-window-log or sliding-window-counter. */
        private Algorithm algorithm;

        /** Bucket size (token-bucket, leaky-bucket). */
        private Long capacity;

        /** Tokens added per refill-period (token-bucket). */
        private Long refillTokens = 1L;

        /** Period over which refill-tokens are added, continuously (token-bucket). */
        private Duration refillPeriod;

        /** Units drained per leak-period (leaky-bucket). */
        private Long leakAmount = 1L;

        /** Period over which leak-amount units drain, continuously (leaky-bucket). */
        private Duration leakPeriod;

        /** Requests allowed per window (sliding-window-log, sliding-window-counter). */
        private Long limit;

        /** Rolling window length (sliding-window-log, sliding-window-counter). */
        private Duration window;

        /** Overrides the global failure-mode for this limiter. */
        private FailureMode failureMode;

        /** Builds the validated core configuration. */
        public RateLimitConfig toConfig(String name) {
            if (algorithm == null) {
                throw invalid(name, "algorithm");
            }
            try {
                return switch (algorithm) {
                    case TOKEN_BUCKET -> new RateLimitConfig.TokenBucket(
                            require(name, "capacity", capacity), require(name, "refill-tokens", refillTokens),
                            require(name, "refill-period", refillPeriod));
                    case LEAKY_BUCKET -> new RateLimitConfig.LeakyBucket(
                            require(name, "capacity", capacity), require(name, "leak-amount", leakAmount),
                            require(name, "leak-period", leakPeriod));
                    case SLIDING_WINDOW_LOG -> new RateLimitConfig.SlidingWindowLog(
                            require(name, "limit", limit), require(name, "window", window));
                    case SLIDING_WINDOW_COUNTER -> new RateLimitConfig.SlidingWindowCounter(
                            require(name, "limit", limit), require(name, "window", window));
                };
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("Invalid rate limiter 'ratelimiter.limiters." + name + "': "
                        + e.getMessage(), e);
            }
        }

        private static <T> T require(String name, String property, T value) {
            if (value == null) {
                throw invalid(name, property);
            }
            return value;
        }

        private static IllegalStateException invalid(String name, String property) {
            return new IllegalStateException(
                    "Missing required property 'ratelimiter.limiters." + name + "." + property + "'");
        }

        public Algorithm getAlgorithm() { return algorithm; }
        public void setAlgorithm(Algorithm algorithm) { this.algorithm = algorithm; }
        public Long getCapacity() { return capacity; }
        public void setCapacity(Long capacity) { this.capacity = capacity; }
        public Long getRefillTokens() { return refillTokens; }
        public void setRefillTokens(Long refillTokens) { this.refillTokens = refillTokens; }
        public Duration getRefillPeriod() { return refillPeriod; }
        public void setRefillPeriod(Duration refillPeriod) { this.refillPeriod = refillPeriod; }
        public Long getLeakAmount() { return leakAmount; }
        public void setLeakAmount(Long leakAmount) { this.leakAmount = leakAmount; }
        public Duration getLeakPeriod() { return leakPeriod; }
        public void setLeakPeriod(Duration leakPeriod) { this.leakPeriod = leakPeriod; }
        public Long getLimit() { return limit; }
        public void setLimit(Long limit) { this.limit = limit; }
        public Duration getWindow() { return window; }
        public void setWindow(Duration window) { this.window = window; }
        public FailureMode getFailureMode() { return failureMode; }
        public void setFailureMode(FailureMode failureMode) { this.failureMode = failureMode; }
    }
}
