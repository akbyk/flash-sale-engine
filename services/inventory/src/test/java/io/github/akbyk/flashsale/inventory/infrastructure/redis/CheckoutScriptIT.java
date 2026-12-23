package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

class CheckoutScriptIT extends ScriptTest {

    private static final long LATER = NOW + 300_000;

    CheckoutScriptIT(@Autowired StringRedisTemplate redis) {
        super(redis);
    }

    @Test
    void startsTheCheckoutAndExtendsTheHold() {
        hold("r1", "HELD", NOW + 1);

        assertThat(checkout("b1", NOW)).containsExactly("CHECKING_OUT", "" + LATER);

        assertThat(field("r1", "state")).isEqualTo("CHECKING_OUT");
        assertThat(field("r1", "expiresAt")).isEqualTo("" + LATER);
        assertThat(expiryScore("r1")).isEqualTo(LATER);
    }

    @Test
    void aRepeatGetsTheFirstAnswerAndNoExtraTime() {
        hold("r1", "CHECKING_OUT", NOW + 1000);

        assertThat(checkout("b1", NOW)).containsExactly("CHECKING_OUT", "" + (NOW + 1000));

        assertThat(expiryScore("r1")).isEqualTo(NOW + 1000);
    }

    @ParameterizedTest
    @ValueSource(strings = {"HELD", "CHECKING_OUT"})
    void isTooLateFromTheMomentOfExpiryEvenBeforeTheSweeperRan(String state) {
        hold("r1", state, NOW);

        assertThat(checkout("b1", NOW)).containsExactly("EXPIRED");

        assertThat(field("r1", "state")).isEqualTo(state);
        assertThat(expiryScore("r1")).isEqualTo(NOW);
    }

    @ParameterizedTest
    @ValueSource(strings = {"RELEASED", "COMMITTED"})
    void refusesAHoldThatHasEnded(String state) {
        hold("r1", state, NOW + 1000);

        assertThat(checkout("b1", NOW)).containsExactly("EXPIRED");

        assertThat(field("r1", "state")).isEqualTo(state);
        assertThat(expiryScore("r1")).isNull();
    }

    @Test
    void refusesAnotherBuyer() {
        hold("r1", "HELD", NOW + 1000);

        assertThat(checkout("b2", NOW)).containsExactly("NOT_OWNED");

        assertThat(field("r1", "state")).isEqualTo("HELD");
    }

    @Test
    void unknownReservationIsNotFoundAndNotCreated() {
        assertThat(checkout("b1", NOW)).containsExactly("NOT_FOUND");

        assertThat(redis.keys(sale + "*")).isEmpty();
    }

    @SuppressWarnings("unchecked")
    private List<String> checkout(String buyerId, long now) {
        return run("checkout.lua", List.class, List.of("hold:r1", "expiry"), "r1", buyerId, now, LATER);
    }
}
