package io.github.akbyk.flashsale.waitingroom.application;

import io.github.akbyk.flashsale.waitingroom.domain.JoinResult;
import io.github.akbyk.flashsale.waitingroom.domain.QueueStatus;
import java.time.Instant;
import java.util.UUID;

/** Every method throws {@link QueueUnavailableException} when the line cannot be reached, and can be repeated safely. */
public interface WaitingLine {

    /** @return false if the sale has already ended, because an ended sale never opens again */
    boolean open(UUID saleId);

    /** @return false if the sale was never opened */
    boolean close(UUID saleId);

    JoinResult join(UUID saleId, UUID buyerId, Instant now);

    QueueStatus status(UUID saleId, UUID buyerId, Instant now);

    /** Also gives up an admission, so someone else can be let in. */
    void leave(UUID saleId, UUID buyerId);
}
