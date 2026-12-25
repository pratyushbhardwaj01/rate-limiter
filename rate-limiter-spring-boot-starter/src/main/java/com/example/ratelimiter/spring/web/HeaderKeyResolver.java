package com.example.ratelimiter.spring.web;

import com.example.ratelimiter.spring.annotation.KeyResolver;
import jakarta.servlet.http.HttpServletRequest;

/** Keys by a request header, by default {@code X-API-Key} ({@code ratelimiter.web.api-key-header}). */
public final class HeaderKeyResolver implements KeyResolver {

    private final String headerName;

    public HeaderKeyResolver(String headerName) {
        this.headerName = headerName;
    }

    @Override
    public String resolve(Invocation invocation) {
        HttpServletRequest request = CurrentRequest.get();
        String value = request == null ? null : request.getHeader(headerName);
        return value == null || value.isBlank() ? null : "header:" + value;
    }
}
