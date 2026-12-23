package io.github.akbyk.flashsale.inventory.application;

public enum ReleaseResult {
    RELEASED,
    ALREADY_RELEASED,
    /** The unit is being paid for or is already sold, so it cannot be given back. */
    CHECKOUT_STARTED,
    /** Unknown, or it belongs to another buyer. */
    NOT_FOUND
}
