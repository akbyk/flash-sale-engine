package io.github.akbyk.flashsale.orders.infrastructure.persistence;

import io.github.akbyk.flashsale.orders.application.AnswerRepository;
import io.github.akbyk.flashsale.orders.application.CheckoutCommand;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.Ordered;
import io.github.akbyk.flashsale.orders.domain.OrderStatus;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcAnswerRepository implements AnswerRepository {

    private final JdbcClient jdbc;

    JdbcAnswerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean add(CheckoutCommand command, Ordered answer) {
        int added = jdbc.sql("""
                insert into idempotency_keys (buyer_id, key, request_hash, response_status, response_body)
                values (:buyerId, :key, :requestHash, 202,
                        jsonb_build_object('orderId', cast(:orderId as uuid), 'status', cast(:status as text)))
                on conflict do nothing
                """)
                .param("buyerId", command.buyerId())
                .param("key", command.idempotencyKey())
                .param("requestHash", command.requestHash())
                .param("orderId", answer.orderId())
                .param("status", answer.status().name())
                .update();
        return added == 1;
    }

    @Override
    public Optional<StoredAnswer> find(CheckoutCommand command) {
        return jdbc.sql("""
                select request_hash, response_body ->> 'orderId' as order_id, response_body ->> 'status' as status
                  from idempotency_keys
                 where buyer_id = :buyerId and key = :key
                """)
                .param("buyerId", command.buyerId())
                .param("key", command.idempotencyKey())
                .query((row, rowNumber) -> new StoredAnswer(
                        row.getString("request_hash"),
                        new Ordered(
                                UUID.fromString(row.getString("order_id")),
                                OrderStatus.valueOf(row.getString("status")))))
                .optional();
    }
}
