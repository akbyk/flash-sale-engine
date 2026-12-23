package io.github.akbyk.flashsale.waitingroom.domain;

import java.time.Duration;

/** @param position 1 for the next buyer to be let in */
public record QueuePlace(long position, long queueLength) {

    private static final int FRONT = 50;
    private static final int POLLS_PER_SECOND = 150;

    /**
     * How long the buyer should wait before asking again. The front of the line needs quick news. For everyone else, a
     * longer line means slower polling, so the load stays about the same.
     */
    public Duration pollAfter() {
        return position <= FRONT
                ? Duration.ofSeconds(1)
                : Duration.ofSeconds(Math.clamp(Math.ceilDiv(queueLength, POLLS_PER_SECOND), 2, 15));
    }

    public Duration estimatedWait(int admissionsPerSecond) {
        return Duration.ofSeconds(Math.ceilDiv(position, admissionsPerSecond));
    }
}
