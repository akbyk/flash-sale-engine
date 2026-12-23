package io.github.akbyk.flashsale.inventory.domain;

import java.time.Instant;

public sealed interface CheckoutResult {

    /** The unit stays with the buyer until {@code expiresAt}. A repeated call gets the same time again. */
    record CheckingOut(Instant expiresAt) implements CheckoutResult {}

    /** Too late: the time is over, or the hold has already ended. */
    record HoldExpired() implements CheckoutResult {}

    record NotOwned() implements CheckoutResult {}

    record NotFound() implements CheckoutResult {}
}
