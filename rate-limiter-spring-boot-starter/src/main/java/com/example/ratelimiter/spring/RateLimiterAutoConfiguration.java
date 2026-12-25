package com.example.ratelimiter.spring;

import com.example.ratelimiter.core.FailSafeRateLimiter;
import com.example.ratelimiter.core.FailureMode;
import com.example.ratelimiter.core.RateLimitConfig;
import com.example.ratelimiter.core.RateLimiter;
import com.example.ratelimiter.core.RateLimiterFactory;
import com.example.ratelimiter.core.RateLimiterRegistry;
import com.example.ratelimiter.redis.RedisRateLimiterFactory;
import com.example.ratelimiter.redis.RedisScriptExecutor;
import com.example.ratelimiter.spring.annotation.GlobalKeyResolver;
import com.example.ratelimiter.spring.annotation.KeyResolver;
import com.example.ratelimiter.spring.annotation.RateLimitAspect;
import com.example.ratelimiter.spring.annotation.RateLimitKeyEvaluator;
import com.example.ratelimiter.spring.annotation.RateLimitResultListener;
import com.example.ratelimiter.spring.metrics.MeteredRateLimiter;
import com.example.ratelimiter.spring.web.HeaderKeyResolver;
import com.example.ratelimiter.spring.web.IpKeyResolver;
import com.example.ratelimiter.spring.web.PrincipalKeyResolver;
import com.example.ratelimiter.spring.web.RateLimitExceptionHandler;
import com.example.ratelimiter.spring.web.ResponseHeadersResultListener;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/** Auto-configures Redis-backed rate limiters from {@code ratelimiter.*} properties. */
@AutoConfiguration(afterName = "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration")
@ConditionalOnClass(StringRedisTemplate.class)
@ConditionalOnBooleanProperty(name = "ratelimiter.enabled", matchIfMissing = true)
@EnableConfigurationProperties(RateLimiterProperties.class)
public class RateLimiterAutoConfiguration {

    /** Bean name of the client-IP resolver, used as the default key in web applications. */
    public static final String IP_KEY_RESOLVER_BEAN = "ipKeyResolver";

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(StringRedisTemplate.class)
    public RedisScriptExecutor rateLimiterScriptExecutor(StringRedisTemplate template) {
        return new SpringDataRedisScriptExecutor(template);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(RedisScriptExecutor.class)
    public RateLimiterFactory rateLimiterFactory(RedisScriptExecutor executor, RateLimiterProperties properties) {
        return new RedisRateLimiterFactory(executor, properties.getKeyPrefix());
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(RateLimiterFactory.class)
    public RateLimiterRegistry rateLimiterRegistry(RateLimiterProperties properties, RateLimiterFactory factory,
            ObjectProvider<RateLimiterCustomizer> customizers) {
        RateLimiterRegistry registry = new RateLimiterRegistry();
        for (Map.Entry<String, RateLimiterProperties.Limiter> entry : properties.getLimiters().entrySet()) {
            String name = entry.getKey();
            RateLimiterProperties.Limiter settings = entry.getValue();
            RateLimitConfig config = settings.toConfig(name);
            FailureMode failureMode = settings.getFailureMode() != null
                    ? settings.getFailureMode() : properties.getFailureMode();
            RateLimiter limiter = new FailSafeRateLimiter(factory.create(name, config), failureMode);
            for (RateLimiterCustomizer customizer : customizers.orderedStream().toList()) {
                limiter = customizer.customize(limiter);
            }
            registry.register(limiter);
        }
        return registry;
    }

    @Bean
    @ConditionalOnMissingBean
    public RateLimitKeyEvaluator rateLimitKeyEvaluator(BeanFactory beanFactory) {
        return new RateLimitKeyEvaluator(beanFactory);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(RateLimiterRegistry.class)
    @ConditionalOnClass(name = "org.aspectj.weaver.Advice")
    public static RateLimitAspect rateLimitAspect(ObjectProvider<RateLimiterRegistry> registry,
            ObjectProvider<RateLimitKeyEvaluator> keyEvaluator, BeanFactory beanFactory,
            ObjectProvider<RateLimitResultListener> listeners) {
        // Default key: client IP in servlet apps (bean registered by WebConfiguration), otherwise one global key.
        return new RateLimitAspect(registry::getObject, keyEvaluator.getObject(), beanFactory,
                () -> beanFactory.containsBean(IP_KEY_RESOLVER_BEAN)
                        ? beanFactory.getBean(IP_KEY_RESOLVER_BEAN, KeyResolver.class)
                        : new GlobalKeyResolver(),
                () -> listeners.orderedStream().toList());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(MeterRegistry.class)
    static class MetricsConfiguration {

        @Bean
        RateLimiterCustomizer rateLimiterMetricsCustomizer(ObjectProvider<MeterRegistry> meterRegistry) {
            return limiter -> {
                MeterRegistry registry = meterRegistry.getIfAvailable();
                return registry == null ? limiter : new MeteredRateLimiter(limiter, registry);
            };
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnClass(name = "org.springframework.web.servlet.DispatcherServlet")
    static class WebConfiguration {

        @Bean(IP_KEY_RESOLVER_BEAN)
        @ConditionalOnMissingBean
        IpKeyResolver ipKeyResolver(RateLimiterProperties properties) {
            return new IpKeyResolver(properties.getWeb().isTrustForwardedFor());
        }

        @Bean
        @ConditionalOnMissingBean
        HeaderKeyResolver headerKeyResolver(RateLimiterProperties properties) {
            return new HeaderKeyResolver(properties.getWeb().getApiKeyHeader());
        }

        @Bean
        @ConditionalOnMissingBean
        PrincipalKeyResolver principalKeyResolver() {
            return new PrincipalKeyResolver();
        }

        @Bean
        @ConditionalOnMissingBean
        RateLimitExceptionHandler rateLimitExceptionHandler() {
            return new RateLimitExceptionHandler();
        }

        @Bean
        @ConditionalOnBooleanProperty(name = "ratelimiter.web.headers-on-success", matchIfMissing = true)
        ResponseHeadersResultListener rateLimitResponseHeadersListener() {
            return new ResponseHeadersResultListener();
        }
    }
}
