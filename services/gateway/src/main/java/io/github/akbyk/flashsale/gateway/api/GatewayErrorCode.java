package io.github.akbyk.flashsale.gateway.api;

import io.github.akbyk.flashsale.platform.web.error.ErrorCode;
import org.springframework.http.HttpStatus;

enum GatewayErrorCode implements ErrorCode {
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Service unavailable"),
    GATEWAY_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "Gateway timeout");

    private final HttpStatus status;
    private final String title;

    GatewayErrorCode(HttpStatus status, String title) {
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
