package io.github.akbyk.flashsale.waitingroom.api;

import io.github.akbyk.flashsale.platform.web.error.ErrorCode;
import org.springframework.http.HttpStatus;

enum WaitingRoomErrorCode implements ErrorCode {
    SALE_NOT_FOUND(HttpStatus.NOT_FOUND, "Sale not found"),
    SALE_NOT_LIVE(HttpStatus.CONFLICT, "Sale not live"),
    SOLD_OUT(HttpStatus.CONFLICT, "Sold out"),
    QUEUE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Queue unavailable");

    private final HttpStatus status;
    private final String title;

    WaitingRoomErrorCode(HttpStatus status, String title) {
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
