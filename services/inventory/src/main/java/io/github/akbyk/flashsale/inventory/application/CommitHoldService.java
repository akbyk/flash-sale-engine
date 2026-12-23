package io.github.akbyk.flashsale.inventory.application;

import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class CommitHoldService {

    private final StockGate stockGate;

    CommitHoldService(StockGate stockGate) {
        this.stockGate = stockGate;
    }

    public CommitResult commit(UUID saleId, UUID reservationId) {
        return stockGate.commit(saleId, reservationId);
    }
}
