package io.github.akbyk.flashsale.waitingroom.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.akbyk.flashsale.waitingroom.domain.QueuePlace;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** The numbers are only there while the buyer is waiting, and the token only while they are admitted. */
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record QueueStatusResponse(
        String status,
        Optional<Boolean> allUnitsHeld,
        Optional<Long> position,
        Optional<Long> estimatedWaitSeconds,
        Optional<Long> pollAfterSeconds,
        Optional<String> admissionToken,
        Optional<Instant> admissionExpiresAt) {

    public static QueueStatusResponse waiting(QueuePlace place, int plannedRate) {
        return new QueueStatusResponse(
                "WAITING",
                Optional.of(place.allUnitsHeld()),
                Optional.of(place.position()),
                place.estimatedWait(plannedRate).map(Duration::toSeconds),
                Optional.of(place.pollAfter().toSeconds()),
                Optional.empty(),
                Optional.empty());
    }

    public static QueueStatusResponse admitted(String signedToken, Instant expiresAt) {
        return new QueueStatusResponse(
                "ADMITTED",
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(signedToken),
                Optional.of(expiresAt));
    }

    public static QueueStatusResponse of(String status) {
        return new QueueStatusResponse(
                status,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /** The generated version would print the token. */
    @Override
    public String toString() {
        return "QueueStatusResponse[status=" + status + "]";
    }
}
