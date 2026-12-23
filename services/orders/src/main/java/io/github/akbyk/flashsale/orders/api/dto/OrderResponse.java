package io.github.akbyk.flashsale.orders.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.Ordered;
import io.github.akbyk.flashsale.orders.domain.Order;
import java.util.Optional;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record OrderResponse(UUID orderId, String status, Optional<String> failureReason) {

    public static OrderResponse from(Ordered ordered) {
        return new OrderResponse(ordered.orderId(), ordered.status().name(), Optional.empty());
    }

    public static OrderResponse from(Order order) {
        return new OrderResponse(order.id(), order.status().name(), order.failureReason());
    }
}
