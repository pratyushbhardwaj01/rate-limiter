package com.example.ratelimiter.spring.web;

import com.example.ratelimiter.core.RateLimitResult;
import com.example.ratelimiter.spring.annotation.RateLimitResultListener;
import jakarta.servlet.http.HttpServletResponse;

/** Adds X-RateLimit-* headers to successful responses. */
public final class ResponseHeadersResultListener implements RateLimitResultListener {

    @Override
    public void onAllowed(RateLimitResult result) {
        HttpServletResponse response = CurrentRequest.response();
        if (response != null && !response.isCommitted()) {
            RateLimitHeaders.write(result, response::setHeader);
        }
    }
}
