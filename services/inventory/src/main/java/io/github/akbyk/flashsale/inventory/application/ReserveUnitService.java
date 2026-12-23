package io.github.akbyk.flashsale.inventory.application;

import io.github.akbyk.flashsale.inventory.config.InventoryProperties;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult;
import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import io.github.akbyk.flashsale.platform.security.AdmissionTokens;
import io.github.akbyk.flashsale.platform.web.id.IdGenerator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class ReserveUnitService {

    private final AdmissionTokens tokens;
    private final StockGate stockGate;
    private final IdGenerator ids;
    private final Clock clock;
    private final Duration holdDuration;

    ReserveUnitService(
            AdmissionTokens tokens, StockGate stockGate, IdGenerator ids, Clock clock, InventoryProperties properties) {
        this.tokens = tokens;
        this.stockGate = stockGate;
        this.ids = ids;
        this.clock = clock;
        this.holdDuration = properties.holdDuration();
    }

    public ReservationResult reserve(UUID saleId, UUID buyerId, Optional<String> signedToken, String idempotencyKey) {
        return signedToken
                .flatMap(tokens::verify)
                // A real token is still useless for another sale, or in the hands of another buyer.
                .filter(token ->
                        token.saleId().equals(saleId) && token.buyerId().equals(buyerId))
                .map(token -> attempt(token, idempotencyKey))
                .orElseGet(ReservationResult.NotAdmitted::new);
    }

    /** Expiry is not checked here: only the stock gate can tell a late retry from a new attempt. */
    private ReservationResult attempt(AdmissionToken token, String idempotencyKey) {
        Instant now = clock.instant();
        return stockGate.reserve(
                new ReservationAttempt(token, idempotencyKey, ids.next(), now, now.plus(holdDuration)));
    }
}
