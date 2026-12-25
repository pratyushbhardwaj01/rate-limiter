package com.example.ratelimiter.redis.testsupport;

import java.net.URI;
import org.junit.jupiter.api.Assumptions;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;

/**
 * Locates a Redis server for integration tests, in this order:
 * <ol>
 *   <li>the {@code REDIS_URL} environment variable / {@code ratelimiter.test.redis-url} system property
 *       (e.g. {@code redis://localhost:6379}),</li>
 *   <li>a Testcontainers {@code redis:7-alpine} container when Docker is available,</li>
 *   <li>otherwise the calling test is <em>skipped</em> (aborted), never silently passed.</li>
 * </ol>
 * Tests must use unique key prefixes and never flush the database, so pointing at a shared Redis is safe.
 */
public final class RedisTestServer {

    private static final Object LOCK = new Object();
    private static volatile URI uri;
    private static String unavailableReason;

    private RedisTestServer() {
    }

    /** The Redis URI, or aborts the current test if no Redis is available. */
    public static URI uri() {
        URI resolved = resolve();
        Assumptions.assumeTrue(resolved != null, () -> "Skipping Redis integration test: " + unavailableReason);
        return resolved;
    }

    public static String url() {
        return uri().toString();
    }

    public static String host() {
        return uri().getHost();
    }

    public static int port() {
        return uri().getPort();
    }

    private static URI resolve() {
        if (uri != null || unavailableReason != null) {
            return uri;
        }
        synchronized (LOCK) {
            if (uri != null || unavailableReason != null) {
                return uri;
            }
            String configured = System.getProperty("ratelimiter.test.redis-url", "");
            if (configured.isBlank()) {
                configured = System.getenv().getOrDefault("REDIS_URL", "");
            }
            if (!configured.isBlank()) {
                uri = URI.create(configured);
            } else if (isDockerAvailable()) {
                GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
                redis.start(); // stopped by Testcontainers' Ryuk reaper when the JVM exits
                uri = URI.create("redis://" + redis.getHost() + ":" + redis.getMappedPort(6379));
            } else {
                unavailableReason = "set REDIS_URL or install/start Docker (Docker Desktop or Colima)";
            }
            return uri;
        }
    }

    private static boolean isDockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable e) {
            return false;
        }
    }
}
