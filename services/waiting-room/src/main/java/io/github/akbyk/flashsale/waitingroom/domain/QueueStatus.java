package io.github.akbyk.flashsale.waitingroom.domain;

import io.github.akbyk.flashsale.platform.security.AdmissionToken;

public sealed interface QueueStatus {

    record Waiting(QueuePlace place) implements QueueStatus {}

    record Admitted(AdmissionToken admission) implements QueueStatus {}

    record AdmissionExpired() implements QueueStatus {}

    record NotInQueue() implements QueueStatus {}

    record SoldOut() implements QueueStatus {}

    record SaleEnded() implements QueueStatus {}

    record SaleNotFound() implements QueueStatus {}
}
