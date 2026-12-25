package com.example.ratelimiter.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ratelimiter.core.RateLimiterRegistry;
import com.example.ratelimiter.redis.testsupport.RedisTestServer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "ratelimiter.key-prefix=demo-test-${random.uuid}")
@AutoConfigureMockMvc
class RateLimiterApplicationTests {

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
    RateLimiterRegistry registry;

    @Test
    void contextLoadsWithAllLimiters() {
        assertThat(registry.names()).containsExactlyInAnyOrder("token-bucket", "leaky-bucket", "sliding-log",
                "sliding-counter", "login-per-account", "login-per-ip", "otp");
    }

    @ParameterizedTest
    @ValueSource(strings = {"token-bucket", "leaky-bucket", "sliding-log", "sliding-counter"})
    void everyAlgorithmEndpointAllowsFiveThenRejects(String endpoint) throws Exception {
        String apiKey = "key-" + endpoint;
        for (int i = 0; i < 5; i++) {
            mvc.perform(get("/api/" + endpoint).header("X-API-Key", apiKey)).andExpect(status().isOk());
        }
        mvc.perform(get("/api/" + endpoint).header("X-API-Key", apiKey))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
        mvc.perform(get("/api/" + endpoint).header("X-API-Key", apiKey + "-other")).andExpect(status().isOk());
    }

    @Test
    void loginIsLimitedPerAccountCaseInsensitively() throws Exception {
        mvc.perform(post("/api/login").param("email", "Alice@x.com")).andExpect(status().isOk());
        mvc.perform(post("/api/login").param("email", "alice@x.com")).andExpect(status().isOk());
        mvc.perform(post("/api/login").param("email", "ALICE@X.COM")).andExpect(status().isOk());
        mvc.perform(post("/api/login").param("email", "alice@x.com"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.limiter").value("login-per-account"));
    }

    @Test
    void otpIsLimitedProgrammatically() throws Exception {
        mvc.perform(post("/api/otp").param("phone", "+15550001")).andExpect(jsonPath("$.remaining").value(1));
        mvc.perform(post("/api/otp").param("phone", "+15550001")).andExpect(jsonPath("$.remaining").value(0));
        mvc.perform(post("/api/otp").param("phone", "+15550001")).andExpect(status().isTooManyRequests());
    }

    @Test
    void exposesMetricsThroughActuator() throws Exception {
        mvc.perform(get("/api/token-bucket").header("X-API-Key", "metrics"));

        mvc.perform(get("/actuator/metrics/ratelimiter.requests"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("ratelimiter.requests"));
    }
}
