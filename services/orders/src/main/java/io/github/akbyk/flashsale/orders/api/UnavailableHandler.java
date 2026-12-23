package io.github.akbyk.flashsale.orders.api;

import io.github.akbyk.flashsale.orders.application.InventoryUnavailableException;
import io.github.akbyk.flashsale.platform.web.error.Problems;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Answers when another system is down or too slow. Runs before the shared handler, which would turn every unknown
 * exception into a 500. There are no stack traces here, because during an outage this happens on every request.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class UnavailableHandler {

    private static final Logger log = LoggerFactory.getLogger(UnavailableHandler.class);

    @ExceptionHandler
    ResponseEntity<?> handle(InventoryUnavailableException ex) {
        log.warn("Inventory gave no clear answer: {}", ex.getMessage());
        return unavailable(
                OrdersErrorCode.STOCK_UNAVAILABLE,
                "The reservation could not be checked. Try again with the same Idempotency-Key.");
    }

    /**
     * Only for an unreachable or overloaded database. Other database errors, such as wrong SQL, are bugs and stay a 500.
     * The order may exist: the connection can break after Postgres has saved it, but before we hear about it.
     */
    @ExceptionHandler({
        DataAccessResourceFailureException.class,
        RecoverableDataAccessException.class,
        TransientDataAccessException.class,
        TransactionException.class
    })
    ResponseEntity<?> handleDatabase(Exception ex) {
        log.warn("Postgres gave no clear answer: {}", ex.toString());
        return unavailable(
                OrdersErrorCode.ORDERS_UNAVAILABLE,
                "The order could not be confirmed. Try again with the same Idempotency-Key.");
    }

    private static ResponseEntity<?> unavailable(OrdersErrorCode code, String detail) {
        return ResponseEntity.of(Problems.of(code, detail))
                .header(HttpHeaders.RETRY_AFTER, "1")
                .build();
    }
}
