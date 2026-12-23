package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import io.github.akbyk.flashsale.inventory.application.SweepLease;
import io.github.akbyk.flashsale.platform.web.id.IdGenerator;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

@Component
class RedisSweepLease implements SweepLease {

    private static final RedisScript<Long> LEASE = RedisScript.of(new ClassPathResource("lua/lease.lua"), Long.class);

    private final RedisScripts scripts;
    private final String ownerId;

    RedisSweepLease(RedisScripts scripts, IdGenerator ids) {
        this.scripts = scripts;
        this.ownerId = ids.next().toString();
    }

    @Override
    public boolean acquire(UUID saleId, Duration duration) {
        List<String> keys = List.of(InventoryKeys.of(saleId, "sweeper"));
        return scripts.execute(LEASE, keys, ownerId, String.valueOf(duration.toMillis())) == 1;
    }
}
