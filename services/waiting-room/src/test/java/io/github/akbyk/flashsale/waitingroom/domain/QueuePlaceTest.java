package io.github.akbyk.flashsale.waitingroom.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class QueuePlaceTest {

    @ParameterizedTest
    @CsvSource({
        "1, 3000, 1", // the front always asks often
        "50, 3000, 1",
        "51, 51, 2", // never faster than 2 s behind the front
        "51, 300, 2",
        "51, 301, 3",
        "3000, 3000, 15", // never slower than 15 s
        "3000, 1000000, 15"
    })
    void aLongerLinePollsMoreSlowly(long position, long queueLength, long seconds) {
        assertThat(new QueuePlace(position, queueLength, false, Optional.empty()).pollAfter())
                .hasSeconds(seconds);
    }

    @ParameterizedTest
    @CsvSource({
        "1, , 1", // not measured yet: the planned 150 per second
        "150, , 1",
        "151, , 2",
        "3000, , 20",
        "3000, 100, 30", // the measured pace wins
        "3000, 0, 3000" // never divided by zero
    })
    void estimatesTheWaitFromThePositionAndThePace(long position, Integer measuredRate, long seconds) {
        assertThat(place(position, false, measuredRate).estimatedWait(150)).contains(Duration.ofSeconds(seconds));
    }

    @Test
    void nobodyKnowsTheWaitWhileAllUnitsAreHeld() {
        assertThat(place(1, true, 100).estimatedWait(150)).isEmpty();
    }

    private static QueuePlace place(long position, boolean allUnitsHeld, Integer measuredRate) {
        return new QueuePlace(position, 3000, allUnitsHeld, Optional.ofNullable(measuredRate));
    }
}
