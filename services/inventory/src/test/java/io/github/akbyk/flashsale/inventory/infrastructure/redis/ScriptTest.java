package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/** For tests that prepare a hold in Redis, call one script directly and look at what changed. */
@SpringBootTest(webEnvironment = WebEnvironment.NONE)
@Import(RedisTestConfiguration.class)
abstract class ScriptTest {

    static final long NOW = 1_798_000_000_000L;

    final StringRedisTemplate redis;
    final String sale = "fs:inv:{" + UUID.randomUUID() + "}:";

    ScriptTest(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @AfterEach
    void cleanUp() {
        redis.delete(redis.keys(sale + "*"));
    }

    <T> T run(String script, Class<T> type, List<String> keys, Object... args) {
        List<String> fullKeys = keys.stream().map(key -> sale + key).toList();
        Object[] texts = Arrays.stream(args).map(String::valueOf).toArray();
        return redis.execute(RedisScript.of(new ClassPathResource("lua/" + script), type), fullKeys, texts);
    }

    void counters(int stock, int committed, int drift) {
        redis.opsForValue()
                .multiSet(Map.of(
                        sale + "stock", "" + stock, sale + "committed", "" + committed, sale + "drift", "" + drift));
    }

    void assertCounters(int stock, int committed, int drift) {
        assertThat(List.of(get("stock"), get("committed"), get("drift")))
                .as("stock, committed, drift")
                .containsExactly("" + stock, "" + committed, "" + drift);
    }

    /** A hold of buyer "b1", as reserve.lua and the later scripts leave it behind. */
    void hold(String id, String state, long expiresAt) {
        redis.opsForHash()
                .putAll(sale + "hold:" + id, Map.of("state", state, "buyerId", "b1", "expiresAt", "" + expiresAt));
        if (state.equals("HELD") || state.equals("CHECKING_OUT")) {
            redis.opsForZSet().add(sale + "expiry", id, expiresAt);
        }
        if (!state.equals("RELEASED")) {
            redis.opsForValue().set(sale + "buyer:b1", id);
        }
    }

    String get(String key) {
        return redis.opsForValue().get(sale + key);
    }

    Object field(String id, String name) {
        return redis.opsForHash().get(sale + "hold:" + id, name);
    }

    Double expiryScore(String id) {
        return redis.opsForZSet().score(sale + "expiry", id);
    }
}
