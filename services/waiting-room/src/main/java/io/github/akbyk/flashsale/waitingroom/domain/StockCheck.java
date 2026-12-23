package io.github.akbyk.flashsale.waitingroom.domain;

import java.util.Set;
import java.util.UUID;

/**
 * What inventory says about a sale at one moment.
 *
 * @param remaining units that nobody holds
 * @param holders those of the buyers we asked about who have a unit
 */
public record StockCheck(int remaining, boolean soldOut, Set<UUID> holders) {

    /** Not sold out: a held unit comes back if its buyer does not pay. */
    public boolean allUnitsHeld() {
        return remaining <= 0 && !soldOut;
    }

    /**
     * How many buyers may have an unused admission at the same time. More than there are units, because some never
     * reserve. Rounded up, so one silent buyer cannot block the last unit until their admission expires.
     */
    public int places(double admissionFactor) {
        return (int) Math.ceil(Math.max(0, remaining) * admissionFactor);
    }
}
