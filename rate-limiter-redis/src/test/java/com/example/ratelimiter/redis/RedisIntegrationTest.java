package com.example.ratelimiter.redis;

import com.example.ratelimiter.core.RateLimitConfig;
import com.example.ratelimiter.core.RateLimiter;
import com.example.ratelimiter.redis.testsupport.RedisTestServer;
import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;

/** Base class for tests against a real Redis (see {@link RedisTestServer}). Each test gets its own key prefix. */
abstract class RedisIntegrationTest {

    static RedisClient client;
    static StatefulRedisConnection<String, String> connection;
    static RedisCommands<String, String> redis;

    RedisRateLimiterFactory factory;
    String prefix;

    @BeforeAll
    static void connect() {
        client = RedisClient.create(RedisTestServer.url());
        connection = client.connect();
        redis = connection.sync();
    }

    @AfterAll
    static void disconnect() {
        if (connection != null) {
            connection.close();
        }
        if (client != null) {
            client.shutdown();
        }
    }

    @BeforeEach
    void newPrefix() {
        prefix = "test-" + UUID.randomUUID();
        factory = new RedisRateLimiterFactory(new LettuceScriptExecutor(redis), prefix);
    }

    RateLimiter limiter(RateLimitConfig config) {
        return factory.create("it", config);
    }

    String redisKey(RateLimiter limiter, String key) {
        return ((AbstractRedisRateLimiter<?>) limiter).redisKey(key);
    }

    static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
