package io.github.akbyk.flashsale.waitingroom.application;

import io.github.akbyk.flashsale.waitingroom.domain.StockCheck;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What one round needs to know.
 *
 * @param places how many buyers may have an unused admission at the same time
 * @param buyersPerSecond the planned pace
 * @param expiresAt of the new admissions
 * @param tokenIds one for each buyer who may be let in now; the pace can never save up for more than that
 */
public record AdmissionRound(
        UUID saleId,
        Instant now,
        StockCheck stock,
        int places,
        int buyersPerSecond,
        Instant expiresAt,
        List<UUID> tokenIds) {}
