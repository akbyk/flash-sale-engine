package io.github.akbyk.flashsale.orders.application;

import io.github.akbyk.flashsale.orders.domain.SaleTerms;
import java.util.UUID;

public interface CapacityRepository {

    /**
     * Sets up the sale if it is new.
     *
     * @return whether the sale has these terms now, from this call or an earlier one
     */
    boolean setUp(UUID saleId, SaleTerms terms);

    boolean exists(UUID saleId);

    /**
     * Counts one more unit as sold.
     *
     * @return false if the whole stock is sold
     */
    boolean takeUnit(UUID saleId);
}
