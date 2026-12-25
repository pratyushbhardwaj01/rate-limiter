package com.example.ratelimiter.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.example.ratelimiter.core.RateLimitExceededException;
import com.example.ratelimiter.core.RateLimiterFactory;
import com.example.ratelimiter.spring.annotation.KeyResolver;
import com.example.ratelimiter.spring.annotation.RateLimit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** The @RateLimit aspect in a non-web application, with an in-memory limiter (no Redis). */
class RateLimitAspectTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(DataRedisAutoConfiguration.class, AopAutoConfiguration.class,
                    RateLimiterAutoConfiguration.class))
            .withPropertyValues(
                    "ratelimiter.limiters.per-user.algorithm=sliding-window-log",
                    "ratelimiter.limiters.per-user.limit=2",
                    "ratelimiter.limiters.per-user.window=1m",
                    "ratelimiter.limiters.per-tenant.algorithm=sliding-window-counter",
                    "ratelimiter.limiters.per-tenant.limit=3",
                    "ratelimiter.limiters.per-tenant.window=1m")
            .withBean(RateLimiterFactory.class, InMemoryRateLimiterFactory::new)
            .withBean(TenantKeyResolver.class)
            .withBean(ReportService.class);

    @Test
    void limitsPerSpelKey() {
        runner.run(context -> {
            ReportService service = context.getBean(ReportService.class);
            assertThat(service.byUser("alice")).isEqualTo("report for alice");
            service.byUser("alice");

            assertThatExceptionOfType(RateLimitExceededException.class)
                    .isThrownBy(() -> service.byUser("alice"))
                    .satisfies(e -> assertThat(e.limiterName()).isEqualTo("per-user"));
            assertThat(service.byUser("bob")).isEqualTo("report for bob");
            assertThat(factory(context).usedByKey).containsEntry("per-user:alice", 2L).containsEntry("per-user:bob", 1L);
        });
    }

    @Test
    void spelCanUseObjectPropertiesAndArgs() {
        runner.run(context -> {
            ReportService service = context.getBean(ReportService.class);
            service.byRequest(new ReportRequest("acme", "q1"));

            assertThat(factory(context).usedByKey).containsKey("per-user:acme/q1");
        });
    }

    @Test
    void usesResolverBeanAndPermits() {
        runner.run(context -> {
            ReportService service = context.getBean(ReportService.class);
            service.export("acme");   // takes 2 of 3 permits

            assertThatExceptionOfType(RateLimitExceededException.class).isThrownBy(() -> service.export("acme"));
            assertThat(factory(context).usedByKey).containsEntry("per-tenant:tenant:acme", 2L);
        });
    }

    @Test
    void appliesEveryRepeatedLimit() {
        runner.run(context -> {
            ReportService service = context.getBean(ReportService.class);
            service.both("alice", "acme");
            service.both("alice", "acme");

            assertThatExceptionOfType(RateLimitExceededException.class)
                    .isThrownBy(() -> service.both("alice", "acme"))
                    .satisfies(e -> assertThat(e.limiterName()).isEqualTo("per-user"));
            assertThat(factory(context).usedByKey).containsEntry("per-tenant:acme", 2L);
        });
    }

    @Test
    void blankKeyFallsBackToGlobalOutsideWebRequests() {
        runner.run(context -> {
            context.getBean(ReportService.class).byUser(null);

            assertThat(factory(context).usedByKey).containsKey("per-user:global");
        });
    }

    private static InMemoryRateLimiterFactory factory(
            org.springframework.boot.test.context.assertj.AssertableApplicationContext context) {
        return (InMemoryRateLimiterFactory) context.getBean(RateLimiterFactory.class);
    }

    record ReportRequest(String tenant, String quarter) {
    }

    static class TenantKeyResolver implements KeyResolver {
        @Override
        public String resolve(Invocation invocation) {
            return "tenant:" + invocation.args()[0];
        }
    }

    static class ReportService {

        @RateLimit(name = "per-user", key = "#userId")
        public String byUser(String userId) {
            return "report for " + userId;
        }

        @RateLimit(name = "per-user", key = "#request.tenant() + '/' + #args[0].quarter()")
        public String byRequest(ReportRequest request) {
            return "ok";
        }

        @RateLimit(name = "per-tenant", resolver = TenantKeyResolver.class, permits = 2)
        public String export(String tenant) {
            return "exported";
        }

        @RateLimit(name = "per-user", key = "#userId")
        @RateLimit(name = "per-tenant", key = "#tenant")
        public String both(String userId, String tenant) {
            return "ok";
        }
    }
}
