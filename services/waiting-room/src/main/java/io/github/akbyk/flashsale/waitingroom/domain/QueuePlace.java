package io.github.akbyk.flashsale.waitingroom.domain;

import java.time.Duration;
import java.util.Optional;

/**
 * @param position 1 for the next buyer to be let in
 * @param allUnitsHeld the line stands still until a unit comes back
 * @param measuredRate how many buyers per second were let in lately; empty at the start of a sale
 */
public record QueuePlace(long position, long queueLength, boolean allUnitsHeld, Optional<Integer> measuredRate) {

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

    /** Empty while all units are held, because nobody knows when one comes back. */
    public Optional<Duration> estimatedWait(int plannedRate) {
        if (allUnitsHeld) {
            return Optional.empty();
        }
        int buyersPerSecond = Math.max(1, measuredRate.orElse(plannedRate));
        return Optional.of(Duration.ofSeconds(Math.ceilDiv(position, buyersPerSecond)));
    }
}
