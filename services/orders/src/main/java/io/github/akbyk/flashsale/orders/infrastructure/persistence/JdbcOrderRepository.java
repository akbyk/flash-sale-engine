package io.github.akbyk.flashsale.orders.infrastructure.persistence;

import io.github.akbyk.flashsale.orders.application.CheckoutCommand;
import io.github.akbyk.flashsale.orders.application.OrderRepository;
import io.github.akbyk.flashsale.orders.domain.Order;
import io.github.akbyk.flashsale.orders.domain.OrderStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOrderRepository implements OrderRepository {

    private final JdbcClient jdbc;

    JdbcOrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The unique indexes decide, not a check before the insert. If another transaction is adding an order for the same
     * buyer or reservation, Postgres waits for it to end.
     */
    @Override
    public boolean add(UUID orderId, CheckoutCommand command, OrderStatus status) {
        int added = jdbc.sql("""
                insert into orders (id, sale_id, buyer_id, reservation_id, status, amount_minor, currency)
                select :orderId, sale_id, :buyerId, :reservationId, :status, price_minor, currency
                  from sale_capacity
                 where sale_id = :saleId
                on conflict do nothing
                """)
                .param("orderId", orderId)
                .param("saleId", command.saleId())
                .param("buyerId", command.buyerId())
                .param("reservationId", command.reservationId())
                .param("status", status.name())
                .update();
        return added == 1;
    }

    @Override
    public Optional<Order> find(UUID orderId) {
        return jdbc.sql("select * from orders where id = :id")
                .param("id", orderId)
                .query(JdbcOrderRepository::toOrder)
                .optional();
    }

    @Override
    public Optional<Order> findByReservation(UUID reservationId) {
        return jdbc.sql("select * from orders where reservation_id = :reservationId")
                .param("reservationId", reservationId)
                .query(JdbcOrderRepository::toOrder)
                .optional();
    }

    private static Order toOrder(ResultSet row, int rowNumber) throws SQLException {
        return new Order(
                row.getObject("id", UUID.class),
                row.getObject("sale_id", UUID.class),
                row.getObject("buyer_id", UUID.class),
                row.getObject("reservation_id", UUID.class),
                OrderStatus.valueOf(row.getString("status")),
                Optional.ofNullable(row.getString("failure_reason")));
    }
}
