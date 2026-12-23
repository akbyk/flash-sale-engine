package io.github.akbyk.flashsale.waitingroom.api;

import io.github.akbyk.flashsale.waitingroom.api.dto.QueueStatusResponse;
import io.github.akbyk.flashsale.waitingroom.application.QueueService;
import io.github.akbyk.flashsale.waitingroom.application.QueueUnavailableException;
import io.github.akbyk.flashsale.waitingroom.config.WaitingRoomProperties;
import io.github.akbyk.flashsale.waitingroom.domain.QueueStatus;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Live updates for buyers. Each stream looks at its buyer's status once a second and sends what has changed.
 *
 * <p>The admission loop does not push to the streams: with several instances, it may run on another one than the
 * instance the buyer is connected to. Redis is the place both can see.
 */
@Component
class QueueStreams {

    /** No limit from the server: each stream ends by itself after {@code streamDuration}. */
    private static final long NO_TIMEOUT = 0;

    private static final Logger log = LoggerFactory.getLogger(QueueStreams.class);

    private final QueueService queue;
    private final QueueResponses responses;
    private final Clock clock;
    private final WaitingRoomProperties properties;
    /** One virtual thread per stream. It sleeps nearly all the time, and a sleeping one costs only a little memory. */
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();

    QueueStreams(QueueService queue, QueueResponses responses, Clock clock, WaitingRoomProperties properties) {
        this.queue = queue;
        this.responses = responses;
        this.clock = clock;
        this.properties = properties;
    }

    /** @param first the status that the request has already read; it is sent at once */
    SseEmitter open(UUID saleId, UUID buyerId, QueueStatus first) {
        SseEmitter emitter = new SseEmitter(NO_TIMEOUT);
        threads.submit(() -> run(emitter, saleId, buyerId, first));
        return emitter;
    }

    /** Runs before the server waits for open requests to finish. Without it, every stream would hold up the shutdown. */
    @EventListener(ContextClosedEvent.class)
    void closeAll() {
        threads.shutdownNow();
    }

    private void run(SseEmitter emitter, UUID saleId, UUID buyerId, QueueStatus first) {
        try {
            sendChanges(emitter, saleId, buyerId, first);
            emitter.complete();
        } catch (InterruptedException e) {
            // The service is stopping. The browser connects again by itself.
            emitter.complete();
        } catch (IOException | IllegalStateException e) {
            // The buyer has closed the page. The server cleans up the request.
            log.debug("A stream of sale {} was closed: {}", saleId, e.toString());
        }
    }

    private void sendChanges(SseEmitter emitter, UUID saleId, UUID buyerId, QueueStatus first)
            throws IOException, InterruptedException {
        Instant end = clock.instant().plus(properties.streamDuration());
        Instant lastSent = clock.instant();
        QueueStatus status = first;
        QueueStatusResponse sent = null;
        while (true) {
            QueueStatusResponse response = responses.of(status);
            if (!response.equals(sent)) {
                emitter.send(SseEmitter.event().name(eventName(status)).data(response, MediaType.APPLICATION_JSON));
                sent = response;
                lastSent = clock.instant();
            }
            if (isFinal(status) || !clock.instant().isBefore(end)) {
                return;
            }
            Thread.sleep(properties.streamInterval());
            if (!clock.instant().isBefore(lastSent.plus(properties.streamHeartbeat()))) {
                // Keeps proxies from closing a quiet connection, and finds out when the buyer has gone.
                emitter.send(SseEmitter.event().name("heartbeat").data("{}"));
                lastSent = clock.instant();
            }
            status = readOrKeep(saleId, buyerId, status);
        }
    }

    /** A short Redis outage must not close thousands of streams, which would all connect again at once. */
    private QueueStatus readOrKeep(UUID saleId, UUID buyerId, QueueStatus last) {
        try {
            return queue.status(saleId, buyerId);
        } catch (QueueUnavailableException e) {
            // Not a warning: every stream comes here every second, and the admission loop already warns.
            log.debug(
                    "Status of sale {} could not be read: {}",
                    saleId,
                    e.getCause().toString());
            return last;
        }
    }

    private static String eventName(QueueStatus status) {
        return switch (status) {
            case QueueStatus.Waiting waiting -> waiting.place().allUnitsHeld() ? "all-held" : "position";
            case QueueStatus.Admitted _ -> "admitted";
            case QueueStatus.AdmissionExpired _ -> "admission-expired";
            case QueueStatus.NotInQueue _ -> "not-in-queue";
            case QueueStatus.SoldOut _ -> "sold-out";
            case QueueStatus.SaleEnded _, QueueStatus.SaleNotFound _ -> "sale-ended";
        };
    }

    /** Nothing more can happen until the buyer does something. */
    private static boolean isFinal(QueueStatus status) {
        return !(status instanceof QueueStatus.Waiting || status instanceof QueueStatus.Admitted);
    }
}
