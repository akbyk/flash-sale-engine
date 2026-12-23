package io.github.akbyk.flashsale.waitingroom.domain;

import io.github.akbyk.flashsale.platform.security.AdmissionToken;

public sealed interface JoinResult {

    /** Also for a buyer who was already in line. */
    record Joined(QueuePlace place) implements JoinResult {}

    /** The buyer was let in before and can still use that admission. */
    record AlreadyAdmitted(AdmissionToken admission) implements JoinResult {}

    record SoldOut() implements JoinResult {}

    record SaleNotLive() implements JoinResult {}

    record SaleNotFound() implements JoinResult {}
}
