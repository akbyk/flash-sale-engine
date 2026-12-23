package io.github.akbyk.flashsale.orders.api;

import io.github.akbyk.flashsale.platform.web.error.ErrorCode;
import org.springframework.http.HttpStatus;

enum OrdersErrorCode implements ErrorCode {
    SALE_NOT_FOUND(HttpStatus.NOT_FOUND, "Sale not found"),
    ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found"),
    RESERVATION_NOT_FOUND(HttpStatus.NOT_FOUND, "Reservation not found"),
    HOLD_EXPIRED(HttpStatus.CONFLICT, "Hold expired"),
    HOLD_NOT_OWNED(HttpStatus.FORBIDDEN, "Hold not owned"),
    SOLD_OUT(HttpStatus.CONFLICT, "Sold out"),
    ALREADY_ORDERED(HttpStatus.CONFLICT, "Already ordered"),
    IDEMPOTENCY_KEY_REUSED(HttpStatus.UNPROCESSABLE_CONTENT, "Idempotency key reused"),
    SALE_ALREADY_ARMED(HttpStatus.CONFLICT, "Sale already armed"),
    STOCK_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Stock unavailable"),
    ORDERS_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Orders unavailable");

    private final HttpStatus status;
    private final String title;

    OrdersErrorCode(HttpStatus status, String title) {
        this.status = status;
        this.title = title;
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String title() {
        return title;
    }
}
