package io.github.akbyk.flashsale.waitingroom.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.akbyk.flashsale.waitingroom.domain.QueuePlace;
import java.util.Optional;

/** The numbers are only there while the buyer is waiting. */
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record QueueStatusResponse(
        String status, Optional<Long> position, Optional<Long> estimatedWaitSeconds, Optional<Long> pollAfterSeconds) {

    public static QueueStatusResponse waiting(QueuePlace place, int admissionRate) {
        return new QueueStatusResponse(
                "WAITING",
                Optional.of(place.position()),
                Optional.of(place.estimatedWait(admissionRate).toSeconds()),
                Optional.of(place.pollAfter().toSeconds()));
    }

    public static QueueStatusResponse of(String status) {
        return new QueueStatusResponse(status, Optional.empty(), Optional.empty(), Optional.empty());
    }
}
