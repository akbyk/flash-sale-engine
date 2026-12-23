package io.github.akbyk.flashsale.waitingroom.api;

import io.github.akbyk.flashsale.platform.web.error.Problems;
import io.github.akbyk.flashsale.waitingroom.application.QueueUnavailableException;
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
class QueueUnavailableHandler {

    private static final Logger log = LoggerFactory.getLogger(QueueUnavailableHandler.class);

    @ExceptionHandler
    ResponseEntity<?> handle(QueueUnavailableException ex) {
        // No stack trace: during an outage this happens on every request.
        log.warn("Redis gave no answer: {}", ex.getCause().toString());
        return ResponseEntity.of(Problems.of(
                        WaitingRoomErrorCode.QUEUE_UNAVAILABLE,
                        "The queue could not be reached. Try again; you do not lose your place."))
                .header(HttpHeaders.RETRY_AFTER, "1")
                .build();
    }
}
