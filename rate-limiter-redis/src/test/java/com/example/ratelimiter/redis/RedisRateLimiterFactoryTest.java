package com.example.ratelimiter.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.example.ratelimiter.core.FailSafeRateLimiter;
import com.example.ratelimiter.core.FailureMode;
import com.example.ratelimiter.core.RateLimitConfig;
import com.example.ratelimiter.core.RateLimitResult;
import com.example.ratelimiter.core.RateLimiter;
import com.example.ratelimiter.core.RateLimiterBackendException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests that need no Redis. */
class RedisRateLimiterFactoryTest {

    private final RedisScriptExecutor unreachable = (script, keys, args) -> {
        throw new IllegalStateException("Unable to connect to localhost:6379");
    };

    @Test
    void createsLimiterMatchingEachConfig() {
        RedisRateLimiterFactory factory = new RedisRateLimiterFactory(unreachable);

        assertThat(factory.create("a", new RateLimitConfig.TokenBucket(1, 1, Duration.ofSeconds(1))))
                .isInstanceOf(TokenBucketRateLimiter.class);
        assertThat(factory.create("b", new RateLimitConfig.LeakyBucket(1, 1, Duration.ofSeconds(1))))
                .isInstanceOf(LeakyBucketRateLimiter.class);
        assertThat(factory.create("c", new RateLimitConfig.SlidingWindowLog(1, Duration.ofSeconds(1))))
                .isInstanceOf(SlidingWindowLogRateLimiter.class);
        assertThat(factory.create("d", new RateLimitConfig.SlidingWindowCounter(1, Duration.ofSeconds(1))))
                .isInstanceOf(SlidingWindowCounterRateLimiter.class);
    }

    @Test
    void buildsClusterSafeKeys() {
        RedisRateLimiterFactory factory = new RedisRateLimiterFactory(unreachable, "myapp");
        var limiter = (AbstractRedisRateLimiter<?>) factory.create("login",
                new RateLimitConfig.SlidingWindowLog(5, Duration.ofMinutes(1)));

        assertThat(limiter.redisKey("alice@mail.com")).isEqualTo("myapp:{login:alice@mail.com}");
        assertThatIllegalArgumentException().isThrownBy(() -> limiter.redisKey(""));
    }

    @Test
    void passesArgumentsInMicroseconds() {
        RecordingExecutor executor = new RecordingExecutor();
        RateLimiter limiter = new RedisRateLimiterFactory(executor, "p")
                .create("api", new RateLimitConfig.TokenBucket(10, 2, Duration.ofMillis(1500)));

        RateLimitResult result = limiter.tryAcquire("u", 3);

        assertThat(executor.script).isEqualTo(RedisScript.TOKEN_BUCKET);
        assertThat(executor.keys).containsExactly("p:{api:u}");
        assertThat(executor.args).containsExactly("10", "2", "1500000", "3");
        assertThat(result.allowed()).isTrue();
        assertThat(result.remaining()).isEqualTo(7);
        assertThat(result.resetAfter()).isEqualTo(Duration.ofMillis(2));
    }

    @Test
    void wrapsRedisErrorsAsBackendExceptions() {
        RateLimiter limiter = new RedisRateLimiterFactory(unreachable)
                .create("api", new RateLimitConfig.TokenBucket(10, 1, Duration.ofSeconds(1)));

        assertThatExceptionOfType(RateLimiterBackendException.class)
                .isThrownBy(() -> limiter.tryAcquire("u"))
                .withMessageContaining("api");
        assertThat(new FailSafeRateLimiter(limiter, FailureMode.OPEN).tryAcquire("u").allowed()).isTrue();
        assertThat(new FailSafeRateLimiter(limiter, FailureMode.CLOSED).tryAcquire("u").allowed()).isFalse();
    }

    @Test
    void scriptsAreBundledWithStableShas() {
        assertThat(List.of(RedisScript.TOKEN_BUCKET, RedisScript.LEAKY_BUCKET, RedisScript.SLIDING_WINDOW_LOG,
                RedisScript.SLIDING_WINDOW_COUNTER))
                .allSatisfy(s -> {
                    assertThat(s.source()).contains("redis.call('TIME')");
                    assertThat(s.sha1()).hasSize(40);
                });
    }

    private static final class RecordingExecutor implements RedisScriptExecutor {
        RedisScript script;
        List<String> keys;
        List<String> args;

        @Override
        public List<Long> execute(RedisScript script, List<String> keys, List<String> args) {
            this.script = script;
            this.keys = keys;
            this.args = args;
            return List.of(1L, 7L, 0L, 2_000L);
        }
    }
}
