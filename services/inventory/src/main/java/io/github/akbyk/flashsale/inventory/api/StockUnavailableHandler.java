package io.github.akbyk.flashsale.inventory.api;

import io.github.akbyk.flashsale.inventory.application.StockUnavailableException;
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
class StockUnavailableHandler {

    private static final Logger log = LoggerFactory.getLogger(StockUnavailableHandler.class);

    @ExceptionHandler
    ResponseEntity<?> handle(StockUnavailableException ex) {
        // No stack trace: during an outage this happens on every request.
        log.warn("Redis gave no answer: {}", ex.getCause().toString());
        return ResponseEntity.of(Problems.of(
                        InventoryErrorCode.STOCK_UNAVAILABLE,
                        "The stock could not be checked. Try again with the same Idempotency-Key."))
                .header(HttpHeaders.RETRY_AFTER, "1")
                .build();
    }
}
