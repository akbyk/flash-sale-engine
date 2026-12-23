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

    @Override
    public boolean exists(UUID saleId) {
        return jdbc.sql("select exists (select 1 from sale_capacity where sale_id = :saleId)")
                .param("saleId", saleId)
                .query(Boolean.class)
                .single();
    }

    /**
     * The backstop. Postgres locks the row, so parallel checkouts take turns. Each one that waited checks the condition
     * again with the new value. Reading the counter first and deciding in Java would let two buyers take the last unit.
     */
    @Override
    public boolean takeUnit(UUID saleId) {
        int updated = jdbc.sql("""
                update sale_capacity
                   set committed = committed + 1
                 where sale_id = :saleId
                   and committed < total_stock
                """).param("saleId", saleId).update();
        return updated == 1;
    }
}
