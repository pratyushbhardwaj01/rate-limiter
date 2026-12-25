package com.example.ratelimiter.redis;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ratelimiter.core.RateLimitConfig;
import com.example.ratelimiter.core.RateLimiter;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Behaviour every algorithm must share. */
class CommonBehaviourIT extends RedisIntegrationTest {

    static Stream<RateLimitConfig> configsWithLimit50() {
        // Long periods so nothing refills/leaks/slides during the test.
        return Stream.of(
                new RateLimitConfig.TokenBucket(50, 1, Duration.ofHours(1)),
                new RateLimitConfig.LeakyBucket(50, 1, Duration.ofHours(1)),
                new RateLimitConfig.SlidingWindowLog(50, Duration.ofHours(1)),
                new RateLimitConfig.SlidingWindowCounter(50, Duration.ofHours(1)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("configsWithLimit50")
    void isAtomicUnderConcurrency(RateLimitConfig config) throws Exception {
        RateLimiter limiter = limiter(config);
        int requests = 200;
        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return limiter.tryAcquire("shared-user").allowed();
                }));
            }
            start.countDown();
            int allowed = 0;
            for (Future<Boolean> result : results) {
                if (result.get()) {
                    allowed++;
                }
            }
            assertThat(allowed).as("exactly the limit is allowed, never more").isEqualTo(50);
        } finally {
            pool.shutdownNow();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("configsWithLimit50")
    void keysHaveIndependentQuotas(RateLimitConfig config) {
        RateLimiter limiter = limiter(config);
        assertThat(limiter.tryAcquire("tenant-a", 50).allowed()).isTrue();
        assertThat(limiter.tryAcquire("tenant-a").allowed()).isFalse();

        assertThat(limiter.tryAcquire("tenant-b", 50).allowed()).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("configsWithLimit50")
    void limitersWithDifferentNamesDoNotShareState(RateLimitConfig config) {
        RateLimiter api = factory.create("api", config);
        RateLimiter login = factory.create("login", config);
        assertThat(api.tryAcquire("same-user", 50).allowed()).isTrue();

        assertThat(login.tryAcquire("same-user", 50).allowed()).isTrue();
        assertThat(api.tryAcquire("same-user").allowed()).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("configsWithLimit50")
    void recoversWhenRedisForgetsTheScripts(RateLimitConfig config) {
        RateLimiter limiter = limiter(config);
        assertThat(limiter.tryAcquire("frank").allowed()).isTrue();

        redis.scriptFlush(); // e.g. Redis restarted: EVALSHA now fails with NOSCRIPT

        assertThat(limiter.tryAcquire("frank").allowed()).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("configsWithLimit50")
    void longKeysAreHashed(RateLimitConfig config) {
        RateLimiter limiter = limiter(config);
        String hugeKey = "h".repeat(10_000);

        assertThat(limiter.tryAcquire(hugeKey).allowed()).isTrue();
        assertThat(redisKey(limiter, hugeKey)).hasSizeLessThan(200).contains("sha256:");
        assertThat(redis.exists(redisKey(limiter, hugeKey))).isEqualTo(1);
    }
}
