package com.example.ratelimiter.redis;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * A Lua script bundled with this library, with its SHA-1 so it can be called with {@code EVALSHA}.
 *
 * @param name   script name (file name without {@code .lua})
 * @param source Lua source
 * @param sha1   lowercase hex SHA-1 of the source, as Redis computes it
 */
public record RedisScript(String name, String source, String sha1) {

    public static final RedisScript TOKEN_BUCKET = load("token_bucket");
    public static final RedisScript LEAKY_BUCKET = load("leaky_bucket");
    public static final RedisScript SLIDING_WINDOW_LOG = load("sliding_window_log");
    public static final RedisScript SLIDING_WINDOW_COUNTER = load("sliding_window_counter");

    public RedisScript {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(sha1, "sha1");
    }

    /** Loads {@code ratelimiter/lua/<name>.lua} from the classpath. */
    public static RedisScript load(String name) {
        String path = "ratelimiter/lua/" + name + ".lua";
        try (InputStream in = RedisScript.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Lua script not found on classpath: " + path);
            }
            String source = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return new RedisScript(name, source, sha1Hex(source));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + path, e);
        }
    }

    private static String sha1Hex(String source) {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            return HexFormat.of().formatHex(sha1.digest(source.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 not available", e);
        }
    }
}
