package com.example.ratelimiter.spring;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ratelimiter.core.FailSafeRateLimiter;
import com.example.ratelimiter.core.FailureMode;
import com.example.ratelimiter.core.RateLimiterFactory;
import com.example.ratelimiter.core.RateLimiterRegistry;
import com.example.ratelimiter.redis.RedisScriptExecutor;
import com.example.ratelimiter.spring.annotation.RateLimitAspect;
import com.example.ratelimiter.spring.metrics.MeteredRateLimiter;
import com.example.ratelimiter.spring.web.HeaderKeyResolver;
import com.example.ratelimiter.spring.web.IpKeyResolver;
import com.example.ratelimiter.spring.web.RateLimitExceptionHandler;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

/** Auto-configuration conditions and wiring. Needs no running Redis (connections are lazy). */
class RateLimiterAutoConfigurationTest {

    private static final String[] LIMITERS = {
            "ratelimiter.limiters.api.algorithm=token-bucket",
            "ratelimiter.limiters.api.capacity=10",
            "ratelimiter.limiters.api.refill-period=1s",
            "ratelimiter.limiters.login.algorithm=sliding-window-log",
            "ratelimiter.limiters.login.limit=5",
            "ratelimiter.limiters.login.window=1m",
            "ratelimiter.limiters.login.failure-mode=closed"};

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(DataRedisAutoConfiguration.class, AopAutoConfiguration.class,
                    RateLimiterAutoConfiguration.class));

    @Test
    void createsLimitersFromProperties() {
        runner.withPropertyValues(LIMITERS).run(context -> {
            assertThat(context).hasSingleBean(RedisScriptExecutor.class)
                    .hasSingleBean(RateLimiterFactory.class)
                    .hasSingleBean(RateLimitAspect.class)
                    .doesNotHaveBean(IpKeyResolver.class)
                    .doesNotHaveBean(RateLimitExceptionHandler.class);
            RateLimiterRegistry registry = context.getBean(RateLimiterRegistry.class);
            assertThat(registry.names()).containsExactlyInAnyOrder("api", "login");
            assertThat(registry.get("api").config().limit()).isEqualTo(10);
            assertThat(registry.get("api")).isInstanceOfSatisfying(FailSafeRateLimiter.class,
                    l -> assertThat(l.failureMode()).isEqualTo(FailureMode.OPEN));
            assertThat(registry.get("login")).isInstanceOfSatisfying(FailSafeRateLimiter.class,
                    l -> assertThat(l.failureMode()).isEqualTo(FailureMode.CLOSED));
        });
    }

    @Test
    void globalFailureModeIsTheDefault() {
        runner.withPropertyValues(LIMITERS).withPropertyValues("ratelimiter.failure-mode=closed").run(context ->
                assertThat(context.getBean(RateLimiterRegistry.class).get("api"))
                        .isInstanceOfSatisfying(FailSafeRateLimiter.class,
                                l -> assertThat(l.failureMode()).isEqualTo(FailureMode.CLOSED)));
    }

    @Test
    void addsMetricsWhenMeterRegistryPresent() {
        runner.withPropertyValues(LIMITERS)
                .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .run(context -> assertThat(context.getBean(RateLimiterRegistry.class).get("api"))
                        .isInstanceOf(MeteredRateLimiter.class));
    }

    @Test
    void canBeDisabled() {
        runner.withPropertyValues(LIMITERS).withPropertyValues("ratelimiter.enabled=false").run(context ->
                assertThat(context).doesNotHaveBean(RateLimiterRegistry.class)
                        .doesNotHaveBean(RateLimitAspect.class));
    }

    @Test
    void failsFastOnInvalidConfiguration() {
        runner.withPropertyValues("ratelimiter.limiters.api.algorithm=token-bucket").run(context ->
                assertThat(context).hasFailed().getFailure()
                        .rootCause().hasMessageContaining("ratelimiter.limiters.api.capacity"));
    }

    @Test
    void backsOffForUserDefinedBeans() {
        RedisScriptExecutor custom = (script, keys, args) -> List.of(1L, 0L, 0L, 0L);
        runner.withPropertyValues(LIMITERS)
                .withBean(RedisScriptExecutor.class, () -> custom)
                .run(context -> {
                    assertThat(context.getBean(RedisScriptExecutor.class)).isSameAs(custom);
                    assertThat(context.getBean(RateLimiterRegistry.class).get("api").tryAcquire("u").allowed())
                            .isTrue();
                });
    }

    @Test
    void registersWebSupportInServletApps() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(DataRedisAutoConfiguration.class,
                        AopAutoConfiguration.class, RateLimiterAutoConfiguration.class))
                .withPropertyValues(LIMITERS)
                .withPropertyValues("ratelimiter.web.api-key-header=X-Client-Id")
                .run(context -> assertThat(context)
                        .hasSingleBean(IpKeyResolver.class)
                        .hasSingleBean(HeaderKeyResolver.class)
                        .hasSingleBean(RateLimitExceptionHandler.class)
                        .hasBean(RateLimiterAutoConfiguration.IP_KEY_RESOLVER_BEAN));
    }
}
