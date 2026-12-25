package com.example.ratelimiter.spring.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Rate-limits calls to the annotated method using the limiter configured under
 * {@code ratelimiter.limiters.<name>}. When the limit is exceeded a
 * {@link com.example.ratelimiter.core.RateLimitExceededException} is thrown (HTTP 429 in web apps).
 *
 * <p>The client key is resolved from, in order: the {@link #key()} SpEL expression, the {@link #resolver()} bean,
 * or the default (client IP in web apps, {@code "global"} otherwise). A null or blank key also falls back to the
 * default. Repeat the annotation to apply several limits, e.g. per account and per IP on a login endpoint.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Repeatable(RateLimits.class)
public @interface RateLimit {

    /** Name of the limiter, i.e. the key under {@code ratelimiter.limiters}. */
    String name();

    /**
     * SpEL expression for the client key. Method parameters are available by name ({@code #userId}), plus
     * {@code #args}, {@code #request} (the current HttpServletRequest in web apps) and beans ({@code @bean}).
     */
    String key() default "";

    /** A {@link KeyResolver} bean type used when no {@link #key()} is given. */
    Class<? extends KeyResolver> resolver() default KeyResolver.class;

    /** Permits taken per call. */
    int permits() default 1;
}
