package io.github.akbyk.flashsale.inventory.domain;

/** The counters of a sale at one moment. */
public record StockLevel(int total, int remaining, int held, int committed) {

    /** Held units can still come back, so an empty stock alone is not "sold out". */
    public boolean soldOut() {
        return committed >= total;
    }
}
