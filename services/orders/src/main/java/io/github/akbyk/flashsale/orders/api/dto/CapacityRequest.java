package io.github.akbyk.flashsale.orders.api.dto;

import io.github.akbyk.flashsale.orders.domain.SaleTerms;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

public record CapacityRequest(
        @NotNull @Positive Integer totalStock,
        @NotNull @PositiveOrZero Long priceMinor,
        @NotNull @Pattern(regexp = "[A-Z]{3}") String currency) {

    public SaleTerms toTerms() {
        return new SaleTerms(totalStock, priceMinor, currency);
    }
}
