package io.github.akbyk.flashsale.inventory.api.dto;

import io.github.akbyk.flashsale.inventory.domain.StockLevel;

public record StockResponse(int remaining, int held, int committed, int total, boolean soldOut) {

    public static StockResponse from(StockLevel level) {
        return new StockResponse(level.remaining(), level.held(), level.committed(), level.total(), level.soldOut());
    }
}
