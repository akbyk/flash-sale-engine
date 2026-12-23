package io.github.akbyk.flashsale.orders.application;

import io.github.akbyk.flashsale.orders.domain.CheckoutResult.Ordered;
import java.util.Optional;

/** Remembers the answer to each idempotency key. */
public interface AnswerRepository {

    /** @return false if the buyer already used this key */
    boolean add(CheckoutCommand command, Ordered answer);

    Optional<StoredAnswer> find(CheckoutCommand command);

    record StoredAnswer(String requestHash, Ordered answer) {}
}
