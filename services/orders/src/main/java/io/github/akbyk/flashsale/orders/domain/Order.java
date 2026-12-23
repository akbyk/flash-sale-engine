package io.github.akbyk.flashsale.orders.domain;

import java.util.Optional;
import java.util.UUID;

public record Order(
        UUID id, UUID saleId, UUID buyerId, UUID reservationId, OrderStatus status, Optional<String> failureReason) {}
