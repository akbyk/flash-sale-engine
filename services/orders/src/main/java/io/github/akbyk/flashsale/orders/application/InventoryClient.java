package io.github.akbyk.flashsale.orders.application;

import java.util.UUID;

/** Both methods can be repeated safely, and throw {@link InventoryUnavailableException} without a clear answer. */
public interface InventoryClient {

    HoldCheckout checkOut(UUID saleId, UUID reservationId, UUID buyerId);

    /** Marks the unit as sold. */
    void commit(UUID saleId, UUID reservationId);

    enum HoldCheckout {
        CHECKING_OUT,
        HOLD_EXPIRED,
        HOLD_NOT_OWNED,
        RESERVATION_NOT_FOUND
    }
}
