package io.github.akbyk.flashsale.inventory.domain;

import java.time.Instant;
import java.util.UUID;

/** Every answer a buyer can get when asking for a unit. */
public sealed interface ReservationResult {

    /** The buyer has the unit until {@code expiresAt}. A repeated request gets the same values again. */
    record Held(UUID reservationId, Instant expiresAt) implements ReservationResult {}

    record AlreadyReserved(UUID reservationId) implements ReservationResult {}

    /** The admission token is missing, not ours, expired, used up, or for another buyer or sale. */
    record NotAdmitted() implements ReservationResult {}

    /** No unit is free now, but one may come back. */
    record AllUnitsHeld() implements ReservationResult {}

    /** Every unit belongs to a confirmed order. */
    record SoldOut() implements ReservationResult {}
}
