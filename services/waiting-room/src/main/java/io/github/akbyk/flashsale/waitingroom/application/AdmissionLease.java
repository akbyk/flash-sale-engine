package io.github.akbyk.flashsale.waitingroom.application;

import java.time.Duration;
import java.util.UUID;

/**
 * Lets one instance at a time run the admission loop of a sale. It only saves double work: two loops at once would
 * still be correct, because {@link Admissions#admit} checks the limits itself.
 */
public interface AdmissionLease {

    /** Takes the lease or extends it, and says whether this instance has it. */
    boolean acquire(UUID saleId, Duration duration);
}
