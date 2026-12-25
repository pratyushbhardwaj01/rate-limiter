package com.example.ratelimiter.spring.annotation;

import java.lang.reflect.Method;

/** Resolves the client key (who is being limited) for a {@link RateLimit}-annotated call. */
@FunctionalInterface
public interface KeyResolver {

    /** Returns the key, or {@code null}/blank to fall back to the default resolver. */
    String resolve(Invocation invocation);

    /** The intercepted call. */
    record Invocation(Method method, Object[] args, Object target) {
    }
}
