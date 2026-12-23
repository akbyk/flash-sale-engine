package io.github.akbyk.flashsale.waitingroom.domain;

public sealed interface JoinResult {

    /** Also for a buyer who was already in line. */
    record Joined(QueuePlace place) implements JoinResult {}

    record SaleNotLive() implements JoinResult {}

    record SaleNotFound() implements JoinResult {}
}
