package io.github.akbyk.flashsale.waitingroom.application;

import io.github.akbyk.flashsale.waitingroom.domain.AdmissionResult;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The admission loop's side of the line. Every method throws {@link QueueUnavailableException} like the line. */
public interface Admissions {

    Set<UUID> openSales();

    /** The loop no longer looks at this sale. */
    void forget(UUID saleId);

    /** Buyers with a valid admission who had no unit when the last round looked. */
    List<UUID> unused(UUID saleId, Instant now);

    /** One atomic step, so two rounds at the same time never let anyone in twice or more buyers than allowed. */
    AdmissionResult admit(AdmissionRound round);
}
