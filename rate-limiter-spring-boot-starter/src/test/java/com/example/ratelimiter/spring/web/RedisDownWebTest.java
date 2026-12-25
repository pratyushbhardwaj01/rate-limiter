package com.example.ratelimiter.spring.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** Redis is unreachable (nothing listens on port 1): limiters apply their failure mode. Needs no Redis. */
@SpringBootTest(classes = TestWebApplication.class, properties = {
        "spring.data.redis.host=127.0.0.1",
        "spring.data.redis.port=1",
        "spring.data.redis.timeout=300ms",
        "spring.data.redis.connect-timeout=300ms",
        "ratelimiter.limiters.small.algorithm=token-bucket",
        "ratelimiter.limiters.small.capacity=1",
        "ratelimiter.limiters.small.refill-period=1h",
        "ratelimiter.limiters.login.algorithm=sliding-window-log",
        "ratelimiter.limiters.login.limit=5",
        "ratelimiter.limiters.login.window=1m",
        "ratelimiter.limiters.login.failure-mode=closed"})
@AutoConfigureMockMvc
class RedisDownWebTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    MeterRegistry meters;

    @Test
    void failOpenLimiterLetsRequestsThrough() throws Exception {
        // Capacity is 1, but with Redis down a fail-open limiter allows everything.
        for (int i = 0; i < 3; i++) {
            mvc.perform(get("/users/alice")).andExpect(status().isOk());
        }
        assertThat(meters.get("ratelimiter.requests").tag("limiter", "small").tag("outcome", "error")
                .counter().count()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void failClosedLimiterRejects() throws Exception {
        mvc.perform(post("/login").param("email", "a@x.com"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "1"));
        assertThat(meters.get("ratelimiter.requests").tag("limiter", "login").tag("outcome", "error")
                .counter().count()).isPositive();
    }
}
