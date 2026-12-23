package io.github.akbyk.flashsale.inventory.application;

import java.time.Duration;
import java.util.UUID;

/**
 * Lets one instance at a time sweep a sale. It only saves double work: two sweepers at once would still be correct,
 * because every hold can be released only once.
 */
public interface SweepLease {

    /** Takes the lease or extends it, and says whether this instance has it. */
    boolean acquire(UUID saleId, Duration duration);
}
