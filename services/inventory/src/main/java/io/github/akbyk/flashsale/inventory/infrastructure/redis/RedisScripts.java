package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import io.github.akbyk.flashsale.inventory.application.StockUnavailableException;
import io.github.akbyk.flashsale.inventory.config.InventoryProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/** Fails closed: without a clear answer from Redis, nothing counts as done. */
@Component
class RedisScripts {

    private final StringRedisTemplate redis;
    private final Semaphore turns;
    private final Duration wait;

    RedisScripts(StringRedisTemplate redis, InventoryProperties properties) {
        this.redis = redis;
        this.turns = new Semaphore(properties.maxRedisCalls(), true);
        this.wait = properties.redisCallWait();
    }

    /**
     * Reads the script once. {@code RedisScript.of(Resource)} looks at the file again on every call to see whether it
     * has changed, and holds the lock of the jar file while it does. Loading a class needs the same lock and cannot let
     * go of its processor, so right after a start, with two processors, the whole service could stop forever.
     */
    static <T> RedisScript<T> load(String name, Class<T> resultType) {
        try {
            String text = new ClassPathResource("lua/" + name).getContentAsString(StandardCharsets.UTF_8);
            return RedisScript.of(text, resultType);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    <T> T execute(RedisScript<T> script, List<String> keys, String... args) {
        return call(template -> template.execute(script, keys, (Object[]) args));
    }

    <T> T call(Function<StringRedisTemplate, T> command) {
        waitForTurn();
        try {
            return command.apply(redis);
        } catch (DataAccessException e) {
            throw new StockUnavailableException(e);
        } finally {
            turns.release();
        }
    }

    /** The command timeout only starts after this, so waiting here does not use it up. Nothing was sent to Redis yet. */
    private void waitForTurn() {
        try {
            if (!turns.tryAcquire(wait.toNanos(), TimeUnit.NANOSECONDS)) {
                throw new StockUnavailableException(new TimeoutException("Too many calls to Redis at the same time"));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StockUnavailableException(e);
        }
    }
}
