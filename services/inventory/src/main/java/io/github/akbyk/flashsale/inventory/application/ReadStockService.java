package io.github.akbyk.flashsale.inventory.application;

import io.github.akbyk.flashsale.inventory.domain.StockCheck;
import io.github.akbyk.flashsale.inventory.domain.StockLevel;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class ReadStockService {

    private final StockGate stockGate;

    ReadStockService(StockGate stockGate) {
        this.stockGate = stockGate;
    }

    public Optional<StockLevel> read(UUID saleId) {
        return stockGate.stockLevel(saleId);
    }

    public Optional<StockCheck> check(UUID saleId, List<UUID> buyerIds) {
        return stockGate.check(saleId, buyerIds);
    }
}
