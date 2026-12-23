package io.github.akbyk.flashsale.waitingroom.domain;

public sealed interface QueueStatus {

    record Waiting(QueuePlace place) implements QueueStatus {}

    record NotInQueue() implements QueueStatus {}

    record SaleEnded() implements QueueStatus {}

    record SaleNotFound() implements QueueStatus {}
}
