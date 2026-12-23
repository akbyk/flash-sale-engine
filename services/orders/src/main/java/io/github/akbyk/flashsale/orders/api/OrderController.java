package io.github.akbyk.flashsale.orders.api;

import io.github.akbyk.flashsale.orders.api.dto.CheckoutRequest;
import io.github.akbyk.flashsale.orders.api.dto.OrderResponse;
import io.github.akbyk.flashsale.orders.application.CheckOutService;
import io.github.akbyk.flashsale.orders.application.CheckoutCommand;
import io.github.akbyk.flashsale.orders.application.FindOrderService;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.AlreadyOrdered;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.HoldExpired;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.HoldNotOwned;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.KeyReused;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.Ordered;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.ReservationNotFound;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.SaleNotFound;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.SoldOut;
import io.github.akbyk.flashsale.orders.domain.Order;
import io.github.akbyk.flashsale.platform.web.error.Problems;
import io.github.akbyk.flashsale.platform.web.request.RequestHeaders;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
class OrderController {

    private final CheckOutService checkOut;
    private final FindOrderService findOrder;

    OrderController(CheckOutService checkOut, FindOrderService findOrder) {
        this.checkOut = checkOut;
        this.findOrder = findOrder;
    }

    /** @param buyerId set by the gateway, which removes this header from outside requests */
    @PostMapping
    ResponseEntity<?> checkOut(
            @RequestHeader(RequestHeaders.BUYER_ID) UUID buyerId,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String idempotencyKey,
            @Valid @RequestBody CheckoutRequest request) {
        var command = new CheckoutCommand(buyerId, request.saleId(), request.reservationId(), idempotencyKey);
        return switch (checkOut.checkOut(command)) {
            case Ordered ordered -> ResponseEntity.accepted().body(OrderResponse.from(ordered));
            case SoldOut() -> problem(OrdersErrorCode.SOLD_OUT, "Every unit of this sale is sold.");
            case AlreadyOrdered() ->
                problem(OrdersErrorCode.ALREADY_ORDERED, "You already have an order in this sale.");
            case HoldExpired() -> problem(OrdersErrorCode.HOLD_EXPIRED, "The reservation has ended.");
            case HoldNotOwned() -> problem(OrdersErrorCode.HOLD_NOT_OWNED, "The reservation belongs to another buyer.");
            case ReservationNotFound() ->
                problem(OrdersErrorCode.RESERVATION_NOT_FOUND, "There is no such reservation in this sale.");
            case SaleNotFound() -> problem(OrdersErrorCode.SALE_NOT_FOUND, "There is no such sale.");
            case KeyReused() ->
                problem(
                        OrdersErrorCode.IDEMPOTENCY_KEY_REUSED,
                        "This Idempotency-Key was already used for a different request.");
        };
    }

    @GetMapping("/{orderId}")
    ResponseEntity<?> find(@PathVariable UUID orderId, @RequestHeader(RequestHeaders.BUYER_ID) UUID buyerId) {
        Optional<Order> order = findOrder.find(orderId, buyerId);
        return order.isPresent()
                ? ResponseEntity.ok(OrderResponse.from(order.get()))
                : problem(OrdersErrorCode.ORDER_NOT_FOUND, "You have no such order.");
    }

    private static ResponseEntity<?> problem(OrdersErrorCode code, String detail) {
        return ResponseEntity.of(Problems.of(code, detail)).build();
    }
}
