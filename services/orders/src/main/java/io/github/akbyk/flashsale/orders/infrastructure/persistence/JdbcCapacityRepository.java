package io.github.akbyk.flashsale.orders.infrastructure.persistence;

import io.github.akbyk.flashsale.orders.application.CapacityRepository;
import io.github.akbyk.flashsale.orders.domain.SaleTerms;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCapacityRepository implements CapacityRepository {

    private final JdbcClient jdbc;

    JdbcCapacityRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Two statements are safe here: the terms of an existing row never change, only its counter does. */
    @Override
    public boolean setUp(UUID saleId, SaleTerms terms) {
        jdbc.sql("""
                insert into sale_capacity (sale_id, total_stock, price_minor, currency)
                values (:saleId, :totalStock, :priceMinor, :currency)
                on conflict (sale_id) do nothing
                """)
                .param("saleId", saleId)
                .param("totalStock", terms.totalStock())
                .param("priceMinor", terms.priceMinor())
                .param("currency", terms.currency())
                .update();
        SaleTerms stored = jdbc.sql("""
                select total_stock, price_minor, currency
                  from sale_capacity
                 where sale_id = :saleId
                """)
                .param("saleId", saleId)
                .query((row, rowNumber) ->
                        new SaleTerms(row.getInt("total_stock"), row.getLong("price_minor"), row.getString("currency")))
                .single();
        return stored.equals(terms);
    }
}
