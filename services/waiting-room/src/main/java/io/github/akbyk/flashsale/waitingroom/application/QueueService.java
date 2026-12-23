package io.github.akbyk.flashsale.waitingroom.application;

import io.github.akbyk.flashsale.waitingroom.domain.JoinResult;
import io.github.akbyk.flashsale.waitingroom.domain.QueueStatus;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** What a buyer can do with the line. */
@Service
public class QueueService {

    private final WaitingLine line;
    private final Clock clock;

    QueueService(WaitingLine line, Clock clock) {
        this.line = line;
        this.clock = clock;
    }

    public JoinResult join(UUID saleId, UUID buyerId) {
        return line.join(saleId, buyerId, clock.instant());
    }

    public QueueStatus status(UUID saleId, UUID buyerId) {
        return line.status(saleId, buyerId, clock.instant());
    }

    public void leave(UUID saleId, UUID buyerId) {
        line.leave(saleId, buyerId);
    }
}
