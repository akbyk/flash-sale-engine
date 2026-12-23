package io.github.akbyk.flashsale.inventory.api;

import io.github.akbyk.flashsale.platform.web.error.ErrorCode;
import org.springframework.http.HttpStatus;

enum InventoryErrorCode implements ErrorCode {
    SALE_ALREADY_ARMED(HttpStatus.CONFLICT, "Sale already armed");

    private final HttpStatus status;
    private final String title;

    InventoryErrorCode(HttpStatus status, String title) {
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
