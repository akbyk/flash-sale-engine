package io.github.akbyk.flashsale.waitingroom.application;

import io.github.akbyk.flashsale.platform.web.id.IdGenerator;
import io.github.akbyk.flashsale.waitingroom.config.WaitingRoomProperties;
import io.github.akbyk.flashsale.waitingroom.domain.AdmissionResult;
import io.github.akbyk.flashsale.waitingroom.domain.StockCheck;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** The admission loop (docs/design.md §6.2). Runs on a schedule and lets buyers in from the front of the line. */
@Service
public class AdmitBuyersService {

    /** Much longer than a round, so the leader keeps it, and short enough to replace a dead leader quickly. */
    private static final Duration LEASE = Duration.ofSeconds(1);

    private static final Logger log = LoggerFactory.getLogger(AdmitBuyersService.class);

    private final Admissions admissions;
    private final AdmissionLease lease;
    private final InventoryClient inventory;
    private final IdGenerator ids;
    private final Clock clock;
    private final WaitingRoomProperties properties;

    AdmitBuyersService(
            Admissions admissions,
            AdmissionLease lease,
            InventoryClient inventory,
            IdGenerator ids,
            Clock clock,
            WaitingRoomProperties properties) {
        this.admissions = admissions;
        this.lease = lease;
        this.inventory = inventory;
        this.ids = ids;
        this.clock = clock;
        this.properties = properties;
    }

    /** One round for every open sale. */
    public void admitBuyers() {
        try {
            for (UUID saleId : admissions.openSales()) {
                if (lease.acquire(saleId, LEASE)) {
                    admitBuyers(saleId);
                }
            }
        } catch (QueueUnavailableException e) {
            log.warn(
                    "No buyers admitted, Redis gave no answer: {}", e.getCause().toString());
        }
    }

    private void admitBuyers(UUID saleId) {
        Instant now = clock.instant();
        StockCheck stock;
        try {
            stock = inventory.check(saleId, admissions.unused(saleId, now));
        } catch (InventoryUnavailableException e) {
            // Without the stock, nobody is let in. Everyone keeps their place, and the next round asks again.
            log.warn(
                    "No buyers admitted to sale {}, inventory gave no answer: {}",
                    saleId,
                    e.getCause().toString());
            return;
        }
        switch (admissions.admit(round(saleId, now, stock))) {
            case AdmissionResult.Admitted(int buyers) -> log.debug("Admitted {} buyers to sale {}", buyers, saleId);
            case AdmissionResult.SoldOut() -> {
                log.info("Sale {} is sold out", saleId);
                admissions.forget(saleId);
            }
            case AdmissionResult.SaleEnded() -> admissions.forget(saleId);
            case AdmissionResult.SaleNotFound() -> log.debug("Sale {} is not open yet", saleId);
        }
    }

    private AdmissionRound round(UUID saleId, Instant now, StockCheck stock) {
        // Whole seconds, like in the signed token.
        Instant expiresAt = now.plus(properties.admissionDuration()).truncatedTo(ChronoUnit.SECONDS);
        List<UUID> tokenIds =
                Stream.generate(ids::next).limit(properties.maxBuyersPerRound()).toList();
        return new AdmissionRound(
                saleId,
                now,
                stock,
                stock.places(properties.admissionFactor()),
                properties.admissionRate(),
                expiresAt,
                tokenIds);
    }
}
