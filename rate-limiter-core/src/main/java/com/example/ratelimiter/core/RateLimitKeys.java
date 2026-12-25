package com.example.ratelimiter.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Helpers for the client keys a limiter partitions its quotas by. */
public final class RateLimitKeys {

    /** Keys longer than this are replaced by their SHA-256 hash so callers can't create huge store keys. */
    public static final int MAX_KEY_LENGTH = 128;

    private RateLimitKeys() {
    }

    /**
     * Validates and normalizes a client key: rejects blank keys, and hashes keys longer than
     * {@link #MAX_KEY_LENGTH} characters.
     */
    public static String normalize(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Rate limit key must not be blank");
        }
        if (key.length() <= MAX_KEY_LENGTH) {
            return key;
        }
        return "sha256:" + sha256Hex(key);
    }

    private static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
