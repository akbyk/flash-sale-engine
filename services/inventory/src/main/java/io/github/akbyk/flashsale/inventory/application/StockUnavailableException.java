package io.github.akbyk.flashsale.inventory.application;

/**
 * The stock gate gave no answer. It is unknown whether the step happened, so nobody may be told that they have a
 * unit. Repeating the request with the same idempotency key is safe and gives the real answer.
 */
public class StockUnavailableException extends RuntimeException {

    public StockUnavailableException(Throwable cause) {
        super("The stock gate gave no answer", cause);
    }
}
