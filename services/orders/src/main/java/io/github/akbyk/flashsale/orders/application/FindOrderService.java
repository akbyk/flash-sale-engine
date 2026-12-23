package io.github.akbyk.flashsale.orders.application;

import io.github.akbyk.flashsale.orders.domain.Order;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class FindOrderService {

    private final OrderRepository orders;

    FindOrderService(OrderRepository orders) {
        this.orders = orders;
    }

    /** Another buyer's order looks like an unknown one, so nobody can test which ids exist. */
    public Optional<Order> find(UUID orderId, UUID buyerId) {
        return orders.find(orderId).filter(order -> order.buyerId().equals(buyerId));
    }
}
