package com.example.ratelimiter.spring.web;

import com.example.ratelimiter.spring.annotation.RateLimit;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@SpringBootApplication
public class TestWebApplication {

    @Bean
    MeterRegistry meterRegistry() {
        return new SimpleMeterRegistry();
    }

    @RestController
    static class TestController {

        @GetMapping("/ip")
        @RateLimit(name = "small")
        String byIp() {
            return "ok";
        }

        @GetMapping("/users/{userId}")
        @RateLimit(name = "small", key = "#userId")
        String byUser(@PathVariable String userId) {
            return "hello " + userId;
        }

        @GetMapping("/api")
        @RateLimit(name = "small", resolver = HeaderKeyResolver.class)
        String byApiKey() {
            return "ok";
        }

        @GetMapping("/request-header")
        @RateLimit(name = "small", key = "#request.getHeader('X-Tenant')")
        String byTenantHeader() {
            return "ok";
        }

        @PostMapping("/login")
        @RateLimit(name = "login", key = "#email")
        @RateLimit(name = "small")
        String login(@RequestParam String email) {
            return "logged in";
        }
    }
}
