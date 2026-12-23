package io.github.akbyk.flashsale.waitingroom.infrastructure.redis;

import io.github.akbyk.flashsale.platform.web.id.IdGenerator;
import io.github.akbyk.flashsale.waitingroom.application.AdmissionLease;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

@Component
class RedisAdmissionLease implements AdmissionLease {

    private static final RedisScript<Long> LEASE = RedisScript.of(new ClassPathResource("lua/lease.lua"), Long.class);

    private final RedisScripts scripts;
    private final String ownerId;

    RedisAdmissionLease(RedisScripts scripts, IdGenerator ids) {
        this.scripts = scripts;
        this.ownerId = ids.next().toString();
    }

    @Override
    public boolean acquire(UUID saleId, Duration duration) {
        List<String> keys = List.of(WaitingRoomKeys.of(saleId, "leader"));
        return scripts.execute(LEASE, keys, ownerId, String.valueOf(duration.toMillis())) == 1;
    }
}
