package io.github.akbyk.flashsale.waitingroom.application;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Opens and closes the line of a sale. */
@Service
public class SaleQueueService {

    private static final Logger log = LoggerFactory.getLogger(SaleQueueService.class);

    private final WaitingLine line;

    SaleQueueService(WaitingLine line) {
        this.line = line;
    }

    public boolean open(UUID saleId) {
        boolean opened = line.open(saleId);
        log.info("Opening the queue of sale {}: {}", saleId, opened ? "ok" : "refused, already ended");
        return opened;
    }

    public boolean close(UUID saleId) {
        boolean closed = line.close(saleId);
        log.info("Closing the queue of sale {}: {}", saleId, closed ? "ok" : "refused, never opened");
        return closed;
    }
}
