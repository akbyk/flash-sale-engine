package io.github.akbyk.flashsale.inventory.api.dto;

import io.github.akbyk.flashsale.inventory.domain.StockCheck;
import java.util.Set;
import java.util.UUID;

/** @param holders those of the given buyers who have a held or a sold unit */
public record StockCheckResponse(int remaining, boolean soldOut, Set<UUID> holders) {

    public static StockCheckResponse from(StockCheck check) {
        return new StockCheckResponse(check.level().remaining(), check.level().soldOut(), check.holders());
    }
}
