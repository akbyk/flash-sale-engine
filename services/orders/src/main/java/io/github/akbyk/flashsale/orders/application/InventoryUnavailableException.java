package io.github.akbyk.flashsale.orders.application;

/** Inventory gave no clear answer. It may still have done what it was asked to do. */
public class InventoryUnavailableException extends RuntimeException {

    public InventoryUnavailableException(String message) {
        super(message);
    }

    public InventoryUnavailableException(Throwable cause) {
        super(cause.toString(), cause);
    }
}
