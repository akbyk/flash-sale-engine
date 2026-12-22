package io.github.akbyk.flashsale.platform.web.id;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class IdGeneratorTest {

    private static final Instant NOON = Instant.parse("2026-12-22T12:00:00.123Z");

    @Test
    void createsVersion7WithTheCurrentTime() {
        UUID id = generatorAt(NOON).next();

        assertThat(id.version()).isEqualTo(7);
        assertThat(id.variant()).isEqualTo(2);
        assertThat(id.getMostSignificantBits() >>> 16).isEqualTo(NOON.toEpochMilli());
    }

    @Test
    void laterIdsSortAfterEarlierOnes() {
        String earlier = generatorAt(NOON).next().toString();
        String later = generatorAt(NOON.plusMillis(1)).next().toString();

        assertThat(later).isGreaterThan(earlier);
    }

    @Test
    void idsFromTheSameMillisecondAreUnique() {
        IdGenerator generator = generatorAt(NOON);

        assertThat(Stream.generate(generator::next).limit(100_000).collect(Collectors.toSet()))
                .hasSize(100_000);
    }

    private static IdGenerator generatorAt(Instant instant) {
        return new IdGenerator(Clock.fixed(instant, ZoneOffset.UTC), new SecureRandom());
    }
}
