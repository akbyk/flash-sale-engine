package io.github.akbyk.flashsale.orders.application;

import io.github.akbyk.flashsale.orders.domain.SaleTerms;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class SetUpSaleService {

    private static final Logger log = LoggerFactory.getLogger(SetUpSaleService.class);

    private final CapacityRepository capacities;

    SetUpSaleService(CapacityRepository capacities) {
        this.capacities = capacities;
    }

    public boolean setUp(UUID saleId, SaleTerms terms) {
        boolean accepted = capacities.setUp(saleId, terms);
        log.info("Setting up sale {} with {}: {}", saleId, terms, accepted ? "ok" : "refused, terms differ");
        return accepted;
    }
}
