package com.example.ratelimiter.spring.web;

import com.example.ratelimiter.spring.annotation.KeyResolver;
import jakarta.servlet.http.HttpServletRequest;

/** Keys by client IP. Uses the first X-Forwarded-For entry only when explicitly trusted. */
public final class IpKeyResolver implements KeyResolver {

    private final boolean trustForwardedFor;

    public IpKeyResolver(boolean trustForwardedFor) {
        this.trustForwardedFor = trustForwardedFor;
    }

    @Override
    public String resolve(Invocation invocation) {
        HttpServletRequest request = CurrentRequest.get();
        if (request == null) {
            return null;
        }
        if (trustForwardedFor) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return "ip:" + forwarded.split(",")[0].trim();
            }
        }
        return "ip:" + request.getRemoteAddr();
    }
}
