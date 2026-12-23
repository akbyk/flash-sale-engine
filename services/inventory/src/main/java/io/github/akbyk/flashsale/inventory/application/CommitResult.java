package io.github.akbyk.flashsale.inventory.application;

public enum CommitResult {
    /** The unit is sold, from this call or an earlier one. */
    COMMITTED,
    NOT_FOUND
}
