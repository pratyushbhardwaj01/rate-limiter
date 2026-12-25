package com.example.ratelimiter.spring.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ratelimiter.redis.testsupport.RedisTestServer;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** End to end through Spring MVC against a real Redis. */
@SpringBootTest(classes = TestWebApplication.class, properties = {
        "ratelimiter.key-prefix=web-it-${random.uuid}",
        "ratelimiter.limiters.small.algorithm=token-bucket",
        "ratelimiter.limiters.small.capacity=3",
        "ratelimiter.limiters.small.refill-tokens=1",
        "ratelimiter.limiters.small.refill-period=1h",
        "ratelimiter.limiters.login.algorithm=sliding-window-log",
        "ratelimiter.limiters.login.limit=2",
        "ratelimiter.limiters.login.window=1m"})
@AutoConfigureMockMvc
class RateLimitWebIT {

    /** Runs before the Spring context loads, so the class is skipped (not failed) when no Redis is available. */
    @BeforeAll
    static void requireRedis() {
        RedisTestServer.uri();
    }

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.url", RedisTestServer::url);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    MeterRegistry meters;

    @Test
    void returns429WithHeadersOnceLimitIsExceeded() throws Exception {
        for (int remaining = 2; remaining >= 0; remaining--) {
            mvc.perform(get("/ip").with(r -> { r.setRemoteAddr("10.0.0.1"); return r; }))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-RateLimit-Limit", "3"))
                    .andExpect(header().string("X-RateLimit-Remaining", Integer.toString(remaining)));
        }

        mvc.perform(get("/ip").with(r -> { r.setRemoteAddr("10.0.0.1"); return r; }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "3600"))
                .andExpect(header().string("X-RateLimit-Remaining", "0"))
                .andExpect(header().exists("X-RateLimit-Reset"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.limiter").value("small"));

        // Another IP has its own quota.
        mvc.perform(get("/ip").with(r -> { r.setRemoteAddr("10.0.0.2"); return r; }))
                .andExpect(status().isOk());
    }

    @Test
    void keysBySpelPathVariable() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(get("/users/alice")).andExpect(status().isOk());
        }
        mvc.perform(get("/users/alice")).andExpect(status().isTooManyRequests());
        mvc.perform(get("/users/bob")).andExpect(status().isOk());
    }

    @Test
    void keysByApiKeyHeaderAndFallsBackToIpWithoutIt() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(get("/api").header("X-API-Key", "key-1")).andExpect(status().isOk());
        }
        mvc.perform(get("/api").header("X-API-Key", "key-1")).andExpect(status().isTooManyRequests());
        mvc.perform(get("/api").header("X-API-Key", "key-2")).andExpect(status().isOk());
        // No header: falls back to the client IP instead of a shared bucket.
        mvc.perform(get("/api").with(r -> { r.setRemoteAddr("10.9.9.9"); return r; })).andExpect(status().isOk());
    }

    @Test
    void spelCanReadTheRequest() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(get("/request-header").header("X-Tenant", "acme")).andExpect(status().isOk());
        }
        mvc.perform(get("/request-header").header("X-Tenant", "acme")).andExpect(status().isTooManyRequests());
        mvc.perform(get("/request-header").header("X-Tenant", "globex")).andExpect(status().isOk());
    }

    @Test
    void repeatedLimitsProtectLoginPerAccountAndPerIp() throws Exception {
        // Per account: 2 per minute.
        mvc.perform(post("/login").param("email", "a@x.com").with(ip("10.1.0.1"))).andExpect(status().isOk());
        mvc.perform(post("/login").param("email", "a@x.com").with(ip("10.1.0.2"))).andExpect(status().isOk());
        mvc.perform(post("/login").param("email", "a@x.com").with(ip("10.1.0.3")))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.limiter").value("login"));

        // Per IP: 3 in total, whatever the account.
        mvc.perform(post("/login").param("email", "b@x.com").with(ip("10.2.0.1"))).andExpect(status().isOk());
        mvc.perform(post("/login").param("email", "c@x.com").with(ip("10.2.0.1"))).andExpect(status().isOk());
        mvc.perform(post("/login").param("email", "d@x.com").with(ip("10.2.0.1"))).andExpect(status().isOk());
        mvc.perform(post("/login").param("email", "e@x.com").with(ip("10.2.0.1")))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.limiter").value("small"));
    }

    @Test
    void recordsMetrics() throws Exception {
        double allowedBefore = count("small", "allowed");
        double rejectedBefore = count("small", "rejected");
        for (int i = 0; i < 4; i++) {
            mvc.perform(get("/users/metrics-user"));
        }

        assertThat(count("small", "allowed") - allowedBefore).isEqualTo(3);
        assertThat(count("small", "rejected") - rejectedBefore).isEqualTo(1);
        assertThat(meters.get("ratelimiter.latency").tag("limiter", "small").timer().count()).isPositive();
    }

    private double count(String limiter, String outcome) {
        var counter = meters.find("ratelimiter.requests").tag("limiter", limiter).tag("outcome", outcome).counter();
        return counter == null ? 0 : counter.count();
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor ip(String address) {
        return r -> {
            r.setRemoteAddr(address);
            return r;
        };
    }
}
