package io.github.akbyk.flashsale.waitingroom.domain;

/** What one round of the admission loop did. */
public sealed interface AdmissionResult {

    record Admitted(int buyers) implements AdmissionResult {}

    /** This round found out that every unit is sold. */
    record SoldOut() implements AdmissionResult {}

    /** Closed or sold out before this round. */
    record SaleEnded() implements AdmissionResult {}

    /** Listed, but not open yet. */
    record SaleNotFound() implements AdmissionResult {}
}
