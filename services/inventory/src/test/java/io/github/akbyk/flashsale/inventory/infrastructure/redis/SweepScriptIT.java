package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

class SweepScriptIT extends ScriptTest {

    SweepScriptIT(@Autowired StringRedisTemplate redis) {
        super(redis);
    }

    @Test
    void releasesHoldsFromTheMomentOfExpiry() {
        counters(0, 0, 0);
        hold("exact", "HELD", NOW);
        hold("paying", "CHECKING_OUT", NOW - 1);
        hold("active", "HELD", NOW + 1);

        assertThat(sweep(200)).containsExactlyInAnyOrder("exact", "paying");
        assertThat(sweep(200)).isEmpty();

        assertCounters(2, 0, 0);
        assertThat(field("exact", "state")).isEqualTo("RELEASED");
        assertThat(field("paying", "state")).isEqualTo("RELEASED");
        assertThat(field("active", "state")).isEqualTo("HELD");
        assertThat(expiryScore("active")).isEqualTo(NOW + 1);
        assertThat(redis.getExpire(sale + "hold:exact")).isBetween(3500L, 3600L);
        assertThat(redis.getExpire(sale + "hold:active")).isEqualTo(-1);
    }

    @Test
    void letsTheBuyerReserveAgain() {
        counters(0, 0, 0);
        hold("r1", "HELD", NOW);

        sweep(200);

        assertThat(get("buyer:b1")).isNull();
    }

    @Test
    void takesAtMostTheLimitOldestFirst() {
        counters(0, 0, 0);
        hold("newest", "HELD", NOW);
        hold("oldest", "HELD", NOW - 2);
        hold("middle", "HELD", NOW - 1);

        assertThat(sweep(2)).containsExactly("oldest", "middle");
        assertThat(sweep(2)).containsExactly("newest");
    }

    @Test
    void paysBackDriftBeforeItRefillsTheStock() {
        counters(0, 3, 1);
        hold("r1", "HELD", NOW);
        hold("r2", "HELD", NOW);

        sweep(200);

        assertCounters(1, 3, 0);
    }

    @Test
    void neverReleasesASoldUnit() {
        counters(0, 1, 0);
        hold("r1", "COMMITTED", NOW);
        redis.opsForZSet().add(sale + "expiry", "r1", NOW); // Cannot happen; the script must survive it anyway.

        assertThat(sweep(200)).isEmpty();

        assertCounters(0, 1, 0);
        assertThat(expiryScore("r1")).isNull();
    }

    @SuppressWarnings("unchecked")
    private List<String> sweep(int limit) {
        return run("sweep.lua", List.class, List.of("expiry", "stock", "drift", "hold:", "buyer:"), NOW, limit);
    }
}
