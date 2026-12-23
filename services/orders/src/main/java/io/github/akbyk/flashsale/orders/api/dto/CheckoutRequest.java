package io.github.akbyk.flashsale.orders.api.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record CheckoutRequest(@NotNull UUID saleId, @NotNull UUID reservationId) {}
