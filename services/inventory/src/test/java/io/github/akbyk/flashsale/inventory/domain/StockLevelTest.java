package io.github.akbyk.flashsale.inventory.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class StockLevelTest {

    @Test
    void isSoldOutOnlyWhenEveryUnitIsCommitted() {
        assertThat(new StockLevel(5, 0, 1, 4).soldOut()).isFalse();
        assertThat(new StockLevel(5, 0, 0, 5).soldOut()).isTrue();
    }
}
