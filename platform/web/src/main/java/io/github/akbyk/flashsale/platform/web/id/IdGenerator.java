package io.github.akbyk.flashsale.platform.web.id;

import java.time.Clock;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Creates UUIDv7 ids (RFC 9562): 48 bits of time in milliseconds, then random bits. New ids sort after
 * older ones, so database index inserts stay close together. Java 25 has no built-in UUIDv7.
 *
 * <p>Ids from the same millisecond have no order among themselves.
 */
public final class IdGenerator {

    private final Clock clock;
    private final RandomGenerator random;

    public IdGenerator(Clock clock, RandomGenerator random) {
        this.clock = clock;
        this.random = random;
    }

    public UUID next() {
        // Layout: 48 bits time | 4 bits version (0111) | 12 bits random
        long high = (clock.millis() << 16) | 0x7000L | (random.nextLong() & 0x0FFFL);
        // Layout: 2 bits variant (10) | 62 bits random
        long low = (random.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
        return new UUID(high, low);
    }
}
