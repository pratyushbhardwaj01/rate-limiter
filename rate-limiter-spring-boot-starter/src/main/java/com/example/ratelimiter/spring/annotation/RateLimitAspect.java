package com.example.ratelimiter.spring.annotation;

import com.example.ratelimiter.core.RateLimitExceededException;
import com.example.ratelimiter.core.RateLimitResult;
import com.example.ratelimiter.core.RateLimiter;
import com.example.ratelimiter.core.RateLimiterRegistry;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.util.function.SingletonSupplier;

/**
 * Enforces {@link RateLimit} annotations. Every limit on the method is checked in declaration order; the first
 * rejection throws {@link RateLimitExceededException} and the method is not invoked. (Permits already taken from
 * earlier limits in the same call are not returned.)
 */
@Aspect
public class RateLimitAspect implements Ordered {

    private final Supplier<RateLimiterRegistry> registry;
    private final RateLimitKeyEvaluator keyEvaluator;
    private final BeanFactory beanFactory;
    private final Supplier<KeyResolver> defaultResolver;
    private final Supplier<List<RateLimitResultListener>> listeners;

    /**
     * Dependencies are suppliers so that creating this aspect (which Spring does very early, to build its AOP
     * advisors) does not force the registry and Redis connection to be created before other beans.
     */
    public RateLimitAspect(Supplier<RateLimiterRegistry> registry, RateLimitKeyEvaluator keyEvaluator,
            BeanFactory beanFactory, Supplier<KeyResolver> defaultResolver,
            Supplier<List<RateLimitResultListener>> listeners) {
        this.registry = SingletonSupplier.of(registry);
        this.keyEvaluator = keyEvaluator;
        this.beanFactory = beanFactory;
        this.defaultResolver = SingletonSupplier.of(defaultResolver);
        this.listeners = SingletonSupplier.of(listeners);
    }

    @Around("@annotation(com.example.ratelimiter.spring.annotation.RateLimit)"
            + " || @annotation(com.example.ratelimiter.spring.annotation.RateLimits)")
    public Object enforce(ProceedingJoinPoint joinPoint) throws Throwable {
        Method method = ((MethodSignature) joinPoint.getSignature()).getMethod();
        Object target = joinPoint.getTarget();
        if (target != null) {
            method = AopUtils.getMostSpecificMethod(method, target.getClass());
        }
        Set<RateLimit> limits = AnnotatedElementUtils.findMergedRepeatableAnnotations(method, RateLimit.class);
        KeyResolver.Invocation invocation = new KeyResolver.Invocation(method, joinPoint.getArgs(), target);

        RateLimitResult mostRestrictive = null;
        for (RateLimit limit : limits) {
            RateLimiter limiter = registry.get().get(limit.name());
            String key = resolveKey(limit, invocation);
            RateLimitResult result = limiter.tryAcquire(key, limit.permits());
            if (!result.allowed()) {
                throw new RateLimitExceededException(limiter.name(), key, result);
            }
            if (mostRestrictive == null || result.remaining() < mostRestrictive.remaining()) {
                mostRestrictive = result;
            }
        }
        if (mostRestrictive != null) {
            for (RateLimitResultListener listener : listeners.get()) {
                listener.onAllowed(mostRestrictive);
            }
        }
        return joinPoint.proceed();
    }

    String resolveKey(RateLimit limit, KeyResolver.Invocation invocation) {
        String key = null;
        if (!limit.key().isBlank()) {
            key = keyEvaluator.evaluate(limit.key(), invocation);
        } else if (limit.resolver() != KeyResolver.class) {
            key = beanFactory.getBean(limit.resolver()).resolve(invocation);
        }
        if (key == null || key.isBlank()) {
            key = defaultResolver.get().resolve(invocation);
        }
        if (key == null || key.isBlank()) {
            key = GlobalKeyResolver.GLOBAL_KEY;
        }
        return key;
    }

    /** Runs close to the method, after transactions/security so rejected calls are cheap. */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE - 100;
    }
}
