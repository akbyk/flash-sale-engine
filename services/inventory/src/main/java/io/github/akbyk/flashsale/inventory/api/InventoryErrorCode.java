package io.github.akbyk.flashsale.inventory.api;

import io.github.akbyk.flashsale.platform.web.error.ErrorCode;
import org.springframework.http.HttpStatus;

enum InventoryErrorCode implements ErrorCode {
    NOT_ADMITTED(HttpStatus.FORBIDDEN, "Not admitted"),
    ALREADY_RESERVED(HttpStatus.CONFLICT, "Already reserved"),
    ALL_UNITS_HELD(HttpStatus.CONFLICT, "All units held"),
    SOLD_OUT(HttpStatus.CONFLICT, "Sold out"),
    SALE_ALREADY_ARMED(HttpStatus.CONFLICT, "Sale already armed"),
    STOCK_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Stock unavailable");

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
