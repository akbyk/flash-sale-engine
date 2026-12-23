package io.github.akbyk.flashsale.waitingroom.api;

import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import io.github.akbyk.flashsale.platform.security.AdmissionTokens;
import io.github.akbyk.flashsale.waitingroom.api.dto.QueueStatusResponse;
import io.github.akbyk.flashsale.waitingroom.config.WaitingRoomProperties;
import io.github.akbyk.flashsale.waitingroom.domain.QueuePlace;
import io.github.akbyk.flashsale.waitingroom.domain.QueueStatus;
import org.springframework.stereotype.Component;

/** Builds the body that polls and live updates share. */
@Component
class QueueResponses {

    private final AdmissionTokens tokens;
    private final int admissionRate;

    QueueResponses(AdmissionTokens tokens, WaitingRoomProperties properties) {
        this.tokens = tokens;
        this.admissionRate = properties.admissionRate();
    }

    QueueStatusResponse of(QueueStatus status) {
        return switch (status) {
            case QueueStatus.Waiting(QueuePlace place) -> waiting(place);
            case QueueStatus.Admitted(AdmissionToken admission) -> admitted(admission);
            case QueueStatus.AdmissionExpired() -> QueueStatusResponse.of("ADMISSION_EXPIRED");
            case QueueStatus.NotInQueue() -> QueueStatusResponse.of("NOT_IN_QUEUE");
            case QueueStatus.SoldOut() -> QueueStatusResponse.of("SOLD_OUT");
            case QueueStatus.SaleEnded() -> QueueStatusResponse.of("SALE_ENDED");
            case QueueStatus.SaleNotFound() -> QueueStatusResponse.of("SALE_NOT_FOUND");
        };
    }

    QueueStatusResponse waiting(QueuePlace place) {
        return QueueStatusResponse.waiting(place, admissionRate);
    }

    /** Signing the same admission again gives the same token, so the token itself is never stored. */
    QueueStatusResponse admitted(AdmissionToken admission) {
        return QueueStatusResponse.admitted(tokens.sign(admission), admission.expiresAt());
    }
}
