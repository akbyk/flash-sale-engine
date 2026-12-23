package io.github.akbyk.flashsale.inventory.application;

public enum ArmResult {
    /** The sale has this total, from this call or an earlier one. */
    ARMED,
    /** The sale was already loaded with another total, and nothing was changed. */
    DIFFERENT_TOTAL
}
