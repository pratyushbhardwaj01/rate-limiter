package com.example.ratelimiter.spring.web;

import com.example.ratelimiter.spring.annotation.KeyResolver;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;

/** Keys by the authenticated user's name; anonymous requests fall back to the default (IP) resolver. */
public final class PrincipalKeyResolver implements KeyResolver {

    @Override
    public String resolve(Invocation invocation) {
        HttpServletRequest request = CurrentRequest.get();
        Principal principal = request == null ? null : request.getUserPrincipal();
        return principal == null ? null : "user:" + principal.getName();
    }
}
