package io.github.akbyk.flashsale.inventory.application;

import io.github.akbyk.flashsale.inventory.domain.ReservationResult;
import java.util.UUID;

/** Decides who gets a unit. Every method is one atomic step. */
public interface StockGate {

    ArmResult arm(UUID saleId, int total);

    ReservationResult reserve(ReservationAttempt attempt);
}
