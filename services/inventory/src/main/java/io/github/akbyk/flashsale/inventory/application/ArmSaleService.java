package io.github.akbyk.flashsale.inventory.application;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class ArmSaleService {

    private static final Logger log = LoggerFactory.getLogger(ArmSaleService.class);

    private final StockGate stockGate;

    ArmSaleService(StockGate stockGate) {
        this.stockGate = stockGate;
    }

    public ArmResult arm(UUID saleId, int total) {
        ArmResult result = stockGate.arm(saleId, total);
        log.info("Arming sale {} with {} units: {}", saleId, total, result);
        return result;
    }
}
