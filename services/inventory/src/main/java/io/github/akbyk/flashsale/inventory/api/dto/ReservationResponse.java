package io.github.akbyk.flashsale.inventory.api.dto;

import io.github.akbyk.flashsale.inventory.domain.ReservationResult;
import java.time.Instant;
import java.util.UUID;

public record ReservationResponse(UUID reservationId, Instant expiresAt) {

    public static ReservationResponse from(ReservationResult.Held held) {
        return new ReservationResponse(held.reservationId(), held.expiresAt());
    }
}
