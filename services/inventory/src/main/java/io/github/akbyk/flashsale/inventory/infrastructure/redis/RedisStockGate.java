package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import io.github.akbyk.flashsale.inventory.application.ArmResult;
import io.github.akbyk.flashsale.inventory.application.StockGate;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

@Component
class RedisStockGate implements StockGate {

    private static final RedisScript<String> ARM = RedisScript.of(new ClassPathResource("lua/arm.lua"), String.class);

    private final StringRedisTemplate redis;

    RedisStockGate(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public ArmResult arm(UUID saleId, int total) {
        String result = redis.execute(ARM, List.of(key(saleId, "stock"), key(saleId, "total")), String.valueOf(total));
        return ArmResult.valueOf(result);
    }

    /** The braces are part of the key: Redis Cluster keeps keys with the same text in braces together. */
    private static String key(UUID saleId, String name) {
        return "fs:inv:{" + saleId + "}:" + name;
    }
}
