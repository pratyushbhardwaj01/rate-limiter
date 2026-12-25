package com.example.ratelimiter.demo;

import com.example.ratelimiter.core.RateLimitExceededException;
import com.example.ratelimiter.core.RateLimitResult;
import com.example.ratelimiter.core.RateLimiterRegistry;
import com.example.ratelimiter.spring.annotation.RateLimit;
import com.example.ratelimiter.spring.web.HeaderKeyResolver;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * One endpoint per algorithm, keyed by the X-API-Key header (falling back to the client IP), plus a login endpoint
 * with two limits and an example of programmatic use.
 */
@RestController
@RequestMapping("/api")
public class DemoController {

    private final RateLimiterRegistry limiters;

    public DemoController(RateLimiterRegistry limiters) {
        this.limiters = limiters;
    }

    @GetMapping("/token-bucket")
    @RateLimit(name = "token-bucket", resolver = HeaderKeyResolver.class)
    public Map<String, String> tokenBucket() {
        return Map.of("algorithm", "token-bucket", "message", "Bursts of 5, then 1 request per second");
    }

    @GetMapping("/leaky-bucket")
    @RateLimit(name = "leaky-bucket", resolver = HeaderKeyResolver.class)
    public Map<String, String> leakyBucket() {
        return Map.of("algorithm", "leaky-bucket", "message", "Up to 5 queued, drains 1 every 500 ms");
    }

    @GetMapping("/sliding-log")
    @RateLimit(name = "sliding-log", resolver = HeaderKeyResolver.class)
    public Map<String, String> slidingLog() {
        return Map.of("algorithm", "sliding-window-log", "message", "Exactly 5 requests per rolling 10 s");
    }

    @GetMapping("/sliding-counter")
    @RateLimit(name = "sliding-counter", resolver = HeaderKeyResolver.class)
    public Map<String, String> slidingCounter() {
        return Map.of("algorithm", "sliding-window-counter", "message", "About 5 requests per rolling 10 s");
    }

    /** Brute-force protection: 3 attempts per account per minute AND 10 per client IP per minute. */
    @PostMapping("/login")
    @RateLimit(name = "login-per-account", key = "#email.toLowerCase()")
    @RateLimit(name = "login-per-ip")
    public Map<String, String> login(@RequestParam String email) {
        return Map.of("result", "login attempt accepted for " + email);
    }

    /** Programmatic use without the annotation: 2 OTPs per phone number per minute. */
    @PostMapping("/otp")
    public Map<String, Object> sendOtp(@RequestParam String phone) {
        RateLimitResult result = limiters.get("otp").tryAcquire(phone);
        if (!result.allowed()) {
            throw new RateLimitExceededException("otp", phone, result);
        }
        return Map.of("result", "OTP sent to " + phone, "remaining", result.remaining());
    }
}
