package io.github.akbyk.flashsale.orders.domain;

import java.util.UUID;

public sealed interface CheckoutResult {

    record Ordered(UUID orderId, OrderStatus status) implements CheckoutResult {}

    /** Postgres refused the order: every unit is already counted as sold. */
    record SoldOut() implements CheckoutResult {}

    record AlreadyOrdered() implements CheckoutResult {}

    record HoldExpired() implements CheckoutResult {}

    record HoldNotOwned() implements CheckoutResult {}

    record ReservationNotFound() implements CheckoutResult {}

    record SaleNotFound() implements CheckoutResult {}

    /** The buyer already used this idempotency key for a different request. */
    record KeyReused() implements CheckoutResult {}
}
