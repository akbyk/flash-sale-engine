package io.github.akbyk.flashsale.platform.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.json.JSONException;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

class EventEnvelopeTest {

    /** The wire format from design section 6.10. If this test breaks, other services would break too. */
    private static final String JSON = """
            {
              "eventId": "0193f3c4-7d1e-7a2b-9c3d-4e5f6a7b8c9d",
              "type": "OrderPlaced",
              "version": 1,
              "occurredAt": "2026-12-22T12:00:01.234Z",
              "producer": "orders",
              "saleId": "0193f3c2-0000-7000-8000-000000000001",
              "aggregateId": "0193f3c4-0000-7000-8000-000000000002",
              "traceparent": "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
              "payload": {"note": "hello"}
            }
            """;

    private static final EventEnvelope<TestPayload> EVENT =
            envelope(1, Optional.of("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"));

    private final JsonMapper mapper = JsonMapper.builder().build();

    record TestPayload(String note) {}

    @Test
    void writesTheDocumentedJson() throws JSONException {
        JSONAssert.assertEquals(JSON, mapper.writeValueAsString(EVENT), true);
    }

    @Test
    void readsTheDocumentedJson() {
        assertThat(read(JSON)).isEqualTo(EVENT);
    }

    @Test
    void ignoresFieldsAddedByANewerProducer() {
        assertThat(read(JSON.replaceFirst("\\{", "{\"addedLater\": true,"))).isEqualTo(EVENT);
    }

    @Test
    void leavesOutAMissingTraceparentAndReadsItBack() {
        EventEnvelope<TestPayload> untraced = envelope(1, Optional.empty());

        String json = mapper.writeValueAsString(untraced);

        assertThat(json).doesNotContain("traceparent");
        assertThat(read(json)).isEqualTo(untraced);
    }

    @Test
    void rejectsAnIncompleteEnvelope() {
        assertThatThrownBy(() -> envelope(0, Optional.empty())).hasMessageContaining("version");
        assertThatThrownBy(() -> read(JSON.replace("\"eventId\"", "\"other\""))).hasMessageContaining("eventId");
    }

    private EventEnvelope<TestPayload> read(String json) {
        return mapper.readValue(json, new TypeReference<>() {});
    }

    private static EventEnvelope<TestPayload> envelope(int version, Optional<String> traceparent) {
        return new EventEnvelope<>(
                UUID.fromString("0193f3c4-7d1e-7a2b-9c3d-4e5f6a7b8c9d"),
                "OrderPlaced",
                version,
                Instant.parse("2026-12-22T12:00:01.234Z"),
                "orders",
                UUID.fromString("0193f3c2-0000-7000-8000-000000000001"),
                UUID.fromString("0193f3c4-0000-7000-8000-000000000002"),
                traceparent,
                new TestPayload("hello"));
    }
}
