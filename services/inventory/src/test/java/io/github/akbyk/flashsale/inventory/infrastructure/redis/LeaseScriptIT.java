package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

class LeaseScriptIT extends ScriptTest {

    LeaseScriptIT(@Autowired StringRedisTemplate redis) {
        super(redis);
    }

    @Test
    void onlyTheOwnerCanRenew() {
        assertThat(acquire("a", 5_000)).isTrue();
        assertThat(acquire("b", 60_000)).isFalse();
        assertThat(redis.getExpire(sale + "sweeper")).isLessThanOrEqualTo(5);

        assertThat(acquire("a", 60_000)).isTrue();
        assertThat(redis.getExpire(sale + "sweeper")).isGreaterThan(5);
    }

    @Test
    void anotherInstanceTakesOverWhenItRunsOut() {
        acquire("a", 60_000);
        redis.delete(sale + "sweeper"); // What Redis does when the time is over.

        assertThat(acquire("b", 60_000)).isTrue();
        assertThat(acquire("a", 60_000)).isFalse();
    }

    private boolean acquire(String owner, long millis) {
        return run("lease.lua", Long.class, List.of("sweeper"), owner, millis) == 1;
    }
}
