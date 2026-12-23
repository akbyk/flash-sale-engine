package io.github.akbyk.flashsale.waitingroom.application;

import io.github.akbyk.flashsale.waitingroom.domain.JoinResult;
import io.github.akbyk.flashsale.waitingroom.domain.QueueStatus;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** What a buyer can do with the line. */
@Service
public class QueueService {

    private final WaitingLine line;

    QueueService(WaitingLine line) {
        this.line = line;
    }

    public JoinResult join(UUID saleId, UUID buyerId) {
        return line.join(saleId, buyerId);
    }

    public QueueStatus status(UUID saleId, UUID buyerId) {
        return line.status(saleId, buyerId);
    }

    public void leave(UUID saleId, UUID buyerId) {
        line.leave(saleId, buyerId);
    }
}
