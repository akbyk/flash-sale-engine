package io.github.akbyk.flashsale.waitingroom.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.github.akbyk.flashsale.platform.security.AdmissionTokens;
import io.github.akbyk.flashsale.waitingroom.application.QueueService;
import io.github.akbyk.flashsale.waitingroom.application.QueueUnavailableException;
import io.github.akbyk.flashsale.waitingroom.config.WaitingRoomProperties;
import io.github.akbyk.flashsale.waitingroom.domain.QueuePlace;
import io.github.akbyk.flashsale.waitingroom.domain.QueueStatus;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** When a stream ends without its buyer. The emitter refuses to send once it is complete, which shows the end. */
class QueueStreamsTest {

    private static final QueueStatus WAITING = new QueueStatus.Waiting(new QueuePlace(1, 1, false, Optional.empty()));

    private final QueueService queue = mock(QueueService.class);
    private QueueStreams streams;

    @AfterEach
    void stop() {
        streams.closeAll();
    }

    @Test
    void allStreamsEndWhenTheServiceStops() {
        when(queue.status(any(), any())).thenReturn(WAITING);
        SseEmitter emitter = open(Duration.ofHours(1), Duration.ofHours(1));
        assertThat(hasEnded(emitter)).isFalse();

        streams.closeAll();

        await().until(() -> hasEnded(emitter));
    }

    @Test
    void aForgottenTabDoesNotStayForever() {
        when(queue.status(any(), any())).thenReturn(WAITING);

        SseEmitter emitter = open(Duration.ofMillis(10), Duration.ofMillis(50));

        await().until(() -> hasEnded(emitter));
    }

    @Test
    void aRedisOutageDoesNotEndTheStream() {
        AtomicInteger reads = new AtomicInteger();
        when(queue.status(any(), any())).thenAnswer(call -> {
            if (reads.incrementAndGet() <= 3) {
                throw new QueueUnavailableException(new IllegalStateException("down"));
            }
            return new QueueStatus.SoldOut();
        });

        SseEmitter emitter = open(Duration.ofMillis(10), Duration.ofHours(1));

        await().until(() -> hasEnded(emitter));
        assertThat(reads).hasValue(4);
    }

    private SseEmitter open(Duration interval, Duration duration) {
        var properties = new WaitingRoomProperties(
                "fake-test-admission-token-key-do-not-use",
                150,
                1.5,
                Duration.ofMillis(100),
                Duration.ofSeconds(60),
                URI.create("http://localhost:1"),
                Duration.ofMillis(200),
                interval,
                Duration.ofSeconds(15),
                duration,
                32,
                Duration.ofSeconds(1));
        var tokens = new AdmissionTokens(properties.admissionTokenKey().getBytes());
        streams = new QueueStreams(queue, new QueueResponses(tokens, properties), Clock.systemUTC(), properties);
        return streams.open(UUID.randomUUID(), UUID.randomUUID(), WAITING);
    }

    private static boolean hasEnded(SseEmitter emitter) {
        try {
            emitter.send("still open?");
            return false;
        } catch (Exception e) {
            return true;
        }
    }
}
