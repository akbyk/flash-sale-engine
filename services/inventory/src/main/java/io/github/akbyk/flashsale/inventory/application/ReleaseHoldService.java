package io.github.akbyk.flashsale.inventory.application;

import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class ReleaseHoldService {

    private final StockGate stockGate;

    ReleaseHoldService(StockGate stockGate) {
        this.stockGate = stockGate;
    }

    public ReleaseResult giveBack(UUID saleId, UUID reservationId, UUID buyerId) {
        return stockGate.giveBack(saleId, reservationId, buyerId);
    }
}
