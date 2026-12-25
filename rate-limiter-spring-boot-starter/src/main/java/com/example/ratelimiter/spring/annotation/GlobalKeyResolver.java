package com.example.ratelimiter.spring.annotation;

/** Puts every caller in one shared bucket: protects a resource rather than limiting individual clients. */
public final class GlobalKeyResolver implements KeyResolver {

    public static final String GLOBAL_KEY = "global";

    @Override
    public String resolve(Invocation invocation) {
        return GLOBAL_KEY;
    }
}
