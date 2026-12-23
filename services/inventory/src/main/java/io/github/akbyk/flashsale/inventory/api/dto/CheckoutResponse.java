package io.github.akbyk.flashsale.inventory.api.dto;

import java.time.Instant;

public record CheckoutResponse(Instant expiresAt) {}
