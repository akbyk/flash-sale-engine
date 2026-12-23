package io.github.akbyk.flashsale.inventory.application;

import io.github.akbyk.flashsale.inventory.domain.CheckoutResult;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult;
import io.github.akbyk.flashsale.inventory.domain.StockLevel;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Decides who gets a unit. Every method is one atomic step. */
public interface StockGate {

    ArmResult arm(UUID saleId, int total);

    ReservationResult reserve(ReservationAttempt attempt);

    CheckoutResult checkOut(UUID saleId, UUID reservationId, UUID buyerId, Instant now, Instant newExpiresAt);

    CommitResult commit(UUID saleId, UUID reservationId);

    /** The buyer returns a unit before the checkout. */
    ReleaseResult giveBack(UUID saleId, UUID reservationId, UUID buyerId);

    /** Empty if the sale was never loaded. */
    Optional<StockLevel> stockLevel(UUID saleId);

    Set<UUID> loadedSales();

    /** Returns the units of up to {@code limit} expired holds to stock, and says how many there were. */
    int releaseExpired(UUID saleId, Instant now, int limit);
}
