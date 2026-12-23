package io.github.akbyk.flashsale.inventory.application;

import io.github.akbyk.flashsale.inventory.domain.CheckoutResult;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult;
import java.time.Instant;
import java.util.UUID;

/** Decides who gets a unit. Every method is one atomic step. */
public interface StockGate {

    ArmResult arm(UUID saleId, int total);

    ReservationResult reserve(ReservationAttempt attempt);

    CheckoutResult checkOut(UUID saleId, UUID reservationId, UUID buyerId, Instant now, Instant newExpiresAt);

    CommitResult commit(UUID saleId, UUID reservationId);
}
