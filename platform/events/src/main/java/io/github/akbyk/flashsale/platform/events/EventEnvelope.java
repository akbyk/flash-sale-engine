package io.github.akbyk.flashsale.platform.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The wrapper around every event (design section 6.10). Unknown fields are ignored, so a producer can
 * add an optional field without breaking older consumers.
 *
 * @param eventId identifies this event; consumers use it to skip duplicates
 * @param type the fact that happened, in the past tense, such as {@code OrderPlaced}
 * @param version version of the payload's shape, starting at 1
 * @param producer the service that published the event
 * @param aggregateId the thing the event is about, such as the order
 * @param traceparent W3C trace context, so a trace continues across services; empty without tracing
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record EventEnvelope<T>(
        UUID eventId,
        String type,
        int version,
        Instant occurredAt,
        String producer,
        UUID saleId,
        UUID aggregateId,
        Optional<String> traceparent,
        T payload) {

    public EventEnvelope {
        Objects.requireNonNull(eventId, "eventId");
        requireText(type, "type");
        if (version < 1) {
            throw new IllegalArgumentException("version must be at least 1");
        }
        Objects.requireNonNull(occurredAt, "occurredAt");
        requireText(producer, "producer");
        Objects.requireNonNull(saleId, "saleId");
        Objects.requireNonNull(aggregateId, "aggregateId");
        Objects.requireNonNull(traceparent, "traceparent");
        Objects.requireNonNull(payload, "payload");
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }
}
