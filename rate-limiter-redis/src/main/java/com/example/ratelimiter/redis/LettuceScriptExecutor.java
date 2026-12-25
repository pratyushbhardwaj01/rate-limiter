package com.example.ratelimiter.redis;

import io.lettuce.core.RedisNoScriptException;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.api.sync.RedisScriptingCommands;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * {@link RedisScriptExecutor} for plain (non-Spring) applications using Lettuce. Works with both standalone
 * ({@code connection.sync()}) and cluster ({@code clusterConnection.sync()}) commands.
 */
public final class LettuceScriptExecutor implements RedisScriptExecutor {

    private final RedisScriptingCommands<String, String> commands;

    public LettuceScriptExecutor(RedisScriptingCommands<String, String> commands) {
        this.commands = Objects.requireNonNull(commands, "commands");
    }

    @Override
    public List<Long> execute(RedisScript script, List<String> keys, List<String> args) {
        String[] keyArray = keys.toArray(String[]::new);
        String[] argArray = args.toArray(String[]::new);
        List<Object> reply;
        try {
            reply = commands.evalsha(script.sha1(), ScriptOutputType.MULTI, keyArray, argArray);
        } catch (RedisNoScriptException e) {
            // Script not cached yet (first call, or Redis restarted): EVAL sends the source and caches it.
            reply = commands.eval(script.source(), ScriptOutputType.MULTI, keyArray, argArray);
        }
        List<Long> result = new ArrayList<>(reply.size());
        for (Object value : reply) {
            result.add(((Number) value).longValue());
        }
        return result;
    }
}
