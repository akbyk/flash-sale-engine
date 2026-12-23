package io.github.akbyk.flashsale.inventory.application;

import io.github.akbyk.flashsale.inventory.config.InventoryProperties;
import io.github.akbyk.flashsale.inventory.domain.CheckoutResult;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class CheckOutHoldService {

    private final StockGate stockGate;
    private final Clock clock;
    private final Duration checkoutDuration;

    CheckOutHoldService(StockGate stockGate, Clock clock, InventoryProperties properties) {
        this.stockGate = stockGate;
        this.clock = clock;
        this.checkoutDuration = properties.checkoutDuration();
    }

    public CheckoutResult checkOut(UUID saleId, UUID reservationId, UUID buyerId) {
        Instant now = clock.instant();
        return stockGate.checkOut(saleId, reservationId, buyerId, now, now.plus(checkoutDuration));
    }
}
