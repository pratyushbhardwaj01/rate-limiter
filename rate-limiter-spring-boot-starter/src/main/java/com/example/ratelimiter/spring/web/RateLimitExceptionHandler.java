package com.example.ratelimiter.spring.web;

import com.example.ratelimiter.core.RateLimitExceededException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps {@link RateLimitExceededException} to {@code 429 Too Many Requests} with rate-limit headers. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RateLimitExceptionHandler {

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ProblemDetail> handle(RateLimitExceededException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS,
                "Rate limit '" + e.limiterName() + "' exceeded. Retry after "
                        + Math.max(1, RateLimitHeaders.seconds(e.result().retryAfter())) + " second(s).");
        body.setTitle("Too Many Requests");
        body.setProperty("limiter", e.limiterName());
        HttpHeaders headers = new HttpHeaders();
        RateLimitHeaders.write(e.result(), headers::set);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).headers(headers).body(body);
    }
}
