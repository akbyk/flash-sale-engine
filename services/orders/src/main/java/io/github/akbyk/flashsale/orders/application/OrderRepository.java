package io.github.akbyk.flashsale.orders.application;

import io.github.akbyk.flashsale.orders.domain.Order;
import io.github.akbyk.flashsale.orders.domain.OrderStatus;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository {

    /**
     * Adds an order at the price of its sale.
     *
     * @return false if the reservation or the buyer already has an order, or if the sale is unknown
     */
    boolean add(UUID orderId, CheckoutCommand command, OrderStatus status);

    Optional<Order> find(UUID orderId);

    Optional<Order> findByReservation(UUID reservationId);
}
