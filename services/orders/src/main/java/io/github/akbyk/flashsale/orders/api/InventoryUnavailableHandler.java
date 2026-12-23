package io.github.akbyk.flashsale.orders.api;

import io.github.akbyk.flashsale.orders.application.InventoryUnavailableException;
import io.github.akbyk.flashsale.platform.web.error.Problems;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Runs before the shared handler, which would turn every unknown exception into a 500. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class InventoryUnavailableHandler {

    private static final Logger log = LoggerFactory.getLogger(InventoryUnavailableHandler.class);

    @ExceptionHandler
    ResponseEntity<?> handle(InventoryUnavailableException ex) {
        // No stack trace: during an outage this happens on every request.
        log.warn("Inventory gave no clear answer: {}", ex.getMessage());
        return ResponseEntity.of(Problems.of(
                        OrdersErrorCode.STOCK_UNAVAILABLE,
                        "The reservation could not be checked. Try again with the same Idempotency-Key."))
                .header(HttpHeaders.RETRY_AFTER, "1")
                .build();
    }
}
