package com.example.ratelimiter.spring;

import com.example.ratelimiter.redis.RedisScript;
import com.example.ratelimiter.redis.RedisScriptExecutor;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/**
 * Runs the scripts through the application's own {@link StringRedisTemplate}, so the limiter reuses the
 * {@code spring.data.redis.*} connection settings. Spring uses EVALSHA and falls back to EVAL on NOSCRIPT.
 */
public final class SpringDataRedisScriptExecutor implements RedisScriptExecutor {

    private final StringRedisTemplate template;
    @SuppressWarnings("rawtypes")
    private final Map<String, DefaultRedisScript<List>> scripts = new ConcurrentHashMap<>();

    public SpringDataRedisScriptExecutor(StringRedisTemplate template) {
        this.template = Objects.requireNonNull(template, "template");
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public List<Long> execute(RedisScript script, List<String> keys, List<String> args) {
        DefaultRedisScript<List> redisScript = scripts.computeIfAbsent(script.sha1(),
                sha -> new DefaultRedisScript<>(script.source(), List.class));
        List<Object> reply = template.execute(redisScript, keys, args.toArray());
        if (reply == null) {
            throw new IllegalStateException("Script " + script.name() + " returned no reply");
        }
        List<Long> result = new ArrayList<>(reply.size());
        for (Object value : reply) {
            result.add(((Number) value).longValue());
        }
        return result;
    }
}
