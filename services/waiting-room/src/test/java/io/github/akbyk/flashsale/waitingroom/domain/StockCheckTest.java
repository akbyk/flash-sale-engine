package io.github.akbyk.flashsale.waitingroom.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StockCheckTest {

    @ParameterizedTest
    @CsvSource({"0, 0", "1, 2", "2, 3", "3, 5", "100, 150", "-1, 0"})
    void letsInAFewMoreBuyersThanThereAreUnits(int remaining, int places) {
        assertThat(new StockCheck(remaining, false, Set.of()).places(1.5)).isEqualTo(places);
    }

    @Test
    void soldOutIsNotTheSameAsAllUnitsHeld() {
        assertThat(new StockCheck(1, false, Set.of()).allUnitsHeld()).isFalse();
        assertThat(new StockCheck(0, false, Set.of()).allUnitsHeld()).isTrue();
        assertThat(new StockCheck(0, true, Set.of()).allUnitsHeld()).isFalse();
    }
}
