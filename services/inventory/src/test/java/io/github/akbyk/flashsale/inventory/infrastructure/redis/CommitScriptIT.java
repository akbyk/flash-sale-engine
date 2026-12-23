package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

class CommitScriptIT extends ScriptTest {

    CommitScriptIT(@Autowired StringRedisTemplate redis) {
        super(redis);
    }

    @ParameterizedTest
    @ValueSource(strings = {"HELD", "CHECKING_OUT"})
    void sellsTheUnitOnceHoweverOftenItIsCalled(String state) {
        counters(4, 0, 0);
        hold("r1", state, NOW);

        assertThat(commit()).isEqualTo("COMMITTED");
        assertThat(commit()).isEqualTo("COMMITTED");

        assertCounters(4, 1, 0);
        assertThat(field("r1", "state")).isEqualTo("COMMITTED");
        assertThat(expiryScore("r1")).isNull();
        assertThat(get("buyer:b1")).isEqualTo("r1");
        assertThat(redis.getExpire(sale + "hold:r1")).isBetween(3500L, 3600L);
    }

    @Test
    void aLateConfirmationTakesTheUnitOutOfStockAgain() {
        counters(1, 3, 0);
        hold("r1", "RELEASED", NOW);

        assertThat(commit()).isEqualTo("COMMITTED");
        assertThat(commit()).isEqualTo("COMMITTED");

        assertCounters(0, 4, 0);
        assertThat(get("buyer:b1")).isEqualTo("r1");
    }

    @Test
    void aLateConfirmationWithoutStockCountsAsDrift() {
        counters(0, 3, 0);
        hold("r1", "RELEASED", NOW);

        assertThat(commit()).isEqualTo("COMMITTED");

        assertCounters(0, 4, 1);
    }

    @Test
    void aLateConfirmationKeepsANewerHoldOfTheBuyer() {
        counters(1, 0, 0);
        hold("r1", "RELEASED", NOW);
        hold("r2", "HELD", NOW + 1000);

        commit();

        assertThat(get("buyer:b1")).isEqualTo("r2");
        assertThat(expiryScore("r2")).isEqualTo(NOW + 1000);
    }

    @Test
    void unknownReservationIsNotFoundAndChangesNothing() {
        counters(1, 0, 0);

        assertThat(commit()).isEqualTo("NOT_FOUND");

        assertCounters(1, 0, 0);
        assertThat(redis.hasKey(sale + "hold:r1")).isFalse();
    }

    private String commit() {
        return run(
                "commit.lua",
                String.class,
                List.of("hold:r1", "expiry", "committed", "stock", "drift", "buyer:"),
                "r1");
    }
}
