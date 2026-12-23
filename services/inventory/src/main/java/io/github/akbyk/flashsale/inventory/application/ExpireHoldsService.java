package io.github.akbyk.flashsale.inventory.application;

import io.github.akbyk.flashsale.inventory.config.InventoryProperties;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Returns the units of expired holds to stock. Runs on a schedule. */
@Service
public class ExpireHoldsService {

    static final int BATCH_SIZE = 200;

    private static final Logger log = LoggerFactory.getLogger(ExpireHoldsService.class);

    private final StockGate stockGate;
    private final SweepLease lease;
    private final Clock clock;
    private final Duration leaseDuration;

    ExpireHoldsService(StockGate stockGate, SweepLease lease, Clock clock, InventoryProperties properties) {
        this.stockGate = stockGate;
        this.lease = lease;
        this.clock = clock;
        // Two rounds long, so the leader keeps it between rounds and a dead leader is replaced quickly.
        this.leaseDuration = properties.sweepInterval().multipliedBy(2);
    }

    public void releaseExpired() {
        try {
            for (UUID saleId : stockGate.loadedSales()) {
                sweep(saleId);
            }
        } catch (StockUnavailableException e) {
            // Nothing is lost: expired holds stay in Redis until a later round finds them.
            log.warn("Expired holds could not be released: {}", e.getCause().toString());
        }
    }

    private void sweep(UUID saleId) {
        if (!lease.acquire(saleId, leaseDuration)) {
            return;
        }
        int released;
        do {
            released = stockGate.releaseExpired(saleId, clock.instant(), BATCH_SIZE);
            if (released > 0) {
                log.debug("Released {} expired holds of sale {}", released, saleId);
            }
        } while (released == BATCH_SIZE);
    }
}
