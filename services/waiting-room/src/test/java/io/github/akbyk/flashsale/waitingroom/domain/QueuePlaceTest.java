package io.github.akbyk.flashsale.waitingroom.domain;

import static org.assertj.core.api.Assertions.assertThat;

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
        assertThat(new QueuePlace(position, queueLength).pollAfter()).hasSeconds(seconds);
    }

    @ParameterizedTest
    @CsvSource({"1, 1", "150, 1", "151, 2", "3000, 20"})
    void estimatesTheWaitFromThePosition(long position, long seconds) {
        assertThat(new QueuePlace(position, 3000).estimatedWait(150)).hasSeconds(seconds);
    }
}
