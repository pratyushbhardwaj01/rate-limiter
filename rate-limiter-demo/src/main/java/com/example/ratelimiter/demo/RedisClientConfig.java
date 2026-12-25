package com.example.ratelimiter.demo;

import io.lettuce.core.resource.Delay;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.data.redis.autoconfigure.ClientResourcesBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Lettuce reconnects with exponential backoff of up to 30 s by default. While it is disconnected every limiter
 * applies its failure mode, so a short Redis blip could mean up to ~30 s of fail-open. Capping the backoff at 1 s
 * makes rate limiting resume within about a second of Redis coming back.
 */
@Configuration(proxyBeanMethods = false)
class RedisClientConfig {

    @Bean
    ClientResourcesBuilderCustomizer fastRedisReconnect() {
        return builder -> builder.reconnectDelay(
                Delay.exponential(Duration.ofMillis(50), Duration.ofSeconds(1), 2, TimeUnit.MILLISECONDS));
    }
}
