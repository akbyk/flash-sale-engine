package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

class ReleaseScriptIT extends ScriptTest {

    private static final String SYSTEM = "";

    ReleaseScriptIT(@Autowired StringRedisTemplate redis) {
        super(redis);
    }

    @ParameterizedTest
    @ValueSource(strings = {"b1", SYSTEM})
    void returnsTheUnitOnceHoweverOftenItIsCalled(String by) {
        counters(4, 0, 0);
        hold("r1", "HELD", NOW);

        assertThat(release(by)).isEqualTo("RELEASED");
        assertThat(release(by)).isEqualTo("ALREADY_RELEASED");

        assertCounters(5, 0, 0);
        assertThat(field("r1", "state")).isEqualTo("RELEASED");
        assertThat(expiryScore("r1")).isNull();
        assertThat(get("buyer:b1")).isNull();
        assertThat(redis.getExpire(sale + "hold:r1")).isBetween(3500L, 3600L);
    }

    @Test
    void duringTheCheckoutOnlyTheSystemCanRelease() {
        counters(4, 0, 0);
        hold("r1", "CHECKING_OUT", NOW);

        assertThat(release("b1")).isEqualTo("CHECKOUT_STARTED");
        assertCounters(4, 0, 0);
        assertThat(field("r1", "state")).isEqualTo("CHECKING_OUT");

        assertThat(release(SYSTEM)).isEqualTo("RELEASED");
        assertCounters(5, 0, 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"b1", SYSTEM})
    void aSoldUnitNeverComesBack(String by) {
        counters(4, 1, 0);
        hold("r1", "COMMITTED", NOW);

        assertThat(release(by)).isEqualTo("CHECKOUT_STARTED");

        assertCounters(4, 1, 0);
        assertThat(get("buyer:b1")).isEqualTo("r1");
    }

    @Test
    void paysBackDriftBeforeItRefillsTheStock() {
        counters(0, 3, 1);
        hold("r1", "HELD", NOW);

        assertThat(release(SYSTEM)).isEqualTo("RELEASED");

        assertCounters(0, 3, 0);
    }

    @Test
    void foreignAndUnknownReservationsLookTheSame() {
        counters(4, 0, 0);
        assertThat(release("b1")).isEqualTo("NOT_FOUND");
        assertThat(release(SYSTEM)).isEqualTo("NOT_FOUND");

        hold("r1", "HELD", NOW);
        assertThat(release("b2")).isEqualTo("NOT_FOUND");

        assertCounters(4, 0, 0);
        assertThat(field("r1", "state")).isEqualTo("HELD");
    }

    private String release(String buyerId) {
        return run(
                "release.lua", String.class, List.of("hold:r1", "expiry", "stock", "drift", "buyer:"), "r1", buyerId);
    }
}
