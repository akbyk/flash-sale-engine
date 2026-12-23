package io.github.akbyk.flashsale.waitingroom.infrastructure.redis;

import io.github.akbyk.flashsale.waitingroom.application.QueueUnavailableException;
import java.util.List;
import java.util.function.Function;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

@Component
class RedisScripts {

    private final StringRedisTemplate redis;

    RedisScripts(StringRedisTemplate redis) {
        this.redis = redis;
    }

    <T> T execute(RedisScript<T> script, List<String> keys, String... args) {
        return call(template -> template.execute(script, keys, (Object[]) args));
    }

    <T> T call(Function<StringRedisTemplate, T> command) {
        try {
            return command.apply(redis);
        } catch (DataAccessException e) {
            throw new QueueUnavailableException(e);
        }
    }
}
