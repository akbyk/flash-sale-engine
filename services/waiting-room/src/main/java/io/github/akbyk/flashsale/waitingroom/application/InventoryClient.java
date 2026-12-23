package io.github.akbyk.flashsale.waitingroom.application;

import io.github.akbyk.flashsale.waitingroom.domain.StockCheck;
import java.util.List;
import java.util.UUID;

public interface InventoryClient {

    /**
     * Reads the stock and which of these buyers have a unit, both at the same moment.
     *
     * @throws InventoryUnavailableException without a clear answer
     */
    StockCheck check(UUID saleId, List<UUID> buyerIds);
}
