package io.github.akbyk.flashsale.waitingroom.api;

import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import io.github.akbyk.flashsale.platform.security.AdmissionTokens;
import io.github.akbyk.flashsale.platform.web.error.Problems;
import io.github.akbyk.flashsale.platform.web.request.RequestHeaders;
import io.github.akbyk.flashsale.waitingroom.api.dto.QueueStatusResponse;
import io.github.akbyk.flashsale.waitingroom.application.QueueService;
import io.github.akbyk.flashsale.waitingroom.config.WaitingRoomProperties;
import io.github.akbyk.flashsale.waitingroom.domain.JoinResult;
import io.github.akbyk.flashsale.waitingroom.domain.QueuePlace;
import io.github.akbyk.flashsale.waitingroom.domain.QueueStatus;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The buyer id is set by the gateway, which removes this header from outside requests. */
@RestController
@RequestMapping("/api/v1/sales/{saleId}/queue")
class QueueController {

    private final QueueService queue;
    private final AdmissionTokens tokens;
    private final int admissionRate;

    QueueController(QueueService queue, AdmissionTokens tokens, WaitingRoomProperties properties) {
        this.queue = queue;
        this.tokens = tokens;
        this.admissionRate = properties.admissionRate();
    }

    @PostMapping
    ResponseEntity<?> join(@PathVariable UUID saleId, @RequestHeader(RequestHeaders.BUYER_ID) UUID buyerId) {
        return switch (queue.join(saleId, buyerId)) {
            case JoinResult.Joined(QueuePlace place) ->
                ResponseEntity.accepted().body(QueueStatusResponse.waiting(place, admissionRate));
            case JoinResult.AlreadyAdmitted(AdmissionToken admission) -> ResponseEntity.ok(admitted(admission));
            case JoinResult.SoldOut() ->
                ResponseEntity.of(Problems.of(WaitingRoomErrorCode.SOLD_OUT, "Every unit of this sale is sold."))
                        .build();
            case JoinResult.SaleNotLive() ->
                ResponseEntity.of(Problems.of(WaitingRoomErrorCode.SALE_NOT_LIVE, "This sale has ended."))
                        .build();
            case JoinResult.SaleNotFound() -> saleNotFound();
        };
    }

    @GetMapping("/me")
    ResponseEntity<?> status(@PathVariable UUID saleId, @RequestHeader(RequestHeaders.BUYER_ID) UUID buyerId) {
        return switch (queue.status(saleId, buyerId)) {
            case QueueStatus.Waiting(QueuePlace place) ->
                ResponseEntity.ok(QueueStatusResponse.waiting(place, admissionRate));
            case QueueStatus.Admitted(AdmissionToken admission) -> ResponseEntity.ok(admitted(admission));
            case QueueStatus.AdmissionExpired() -> ResponseEntity.ok(QueueStatusResponse.of("ADMISSION_EXPIRED"));
            case QueueStatus.SoldOut() -> ResponseEntity.ok(QueueStatusResponse.of("SOLD_OUT"));
            case QueueStatus.NotInQueue() -> ResponseEntity.ok(QueueStatusResponse.of("NOT_IN_QUEUE"));
            case QueueStatus.SaleEnded() -> ResponseEntity.ok(QueueStatusResponse.of("SALE_ENDED"));
            case QueueStatus.SaleNotFound() -> saleNotFound();
        };
    }

    @DeleteMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void leave(@PathVariable UUID saleId, @RequestHeader(RequestHeaders.BUYER_ID) UUID buyerId) {
        queue.leave(saleId, buyerId);
    }

    /** Signing the same admission again gives the same token, so the token itself is never stored. */
    private QueueStatusResponse admitted(AdmissionToken admission) {
        return QueueStatusResponse.admitted(tokens.sign(admission), admission.expiresAt());
    }

    private static ResponseEntity<?> saleNotFound() {
        return ResponseEntity.of(Problems.of(
                        WaitingRoomErrorCode.SALE_NOT_FOUND, "There is no such sale, or it is not open yet."))
                .build();
    }
}
