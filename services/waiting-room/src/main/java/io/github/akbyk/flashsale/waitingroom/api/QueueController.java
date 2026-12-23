package io.github.akbyk.flashsale.waitingroom.api;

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
    private final int admissionRate;

    QueueController(QueueService queue, WaitingRoomProperties properties) {
        this.queue = queue;
        this.admissionRate = properties.admissionRate();
    }

    @PostMapping
    ResponseEntity<?> join(@PathVariable UUID saleId, @RequestHeader(RequestHeaders.BUYER_ID) UUID buyerId) {
        return switch (queue.join(saleId, buyerId)) {
            case JoinResult.Joined(QueuePlace place) ->
                ResponseEntity.accepted().body(QueueStatusResponse.waiting(place, admissionRate));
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

    private static ResponseEntity<?> saleNotFound() {
        return ResponseEntity.of(Problems.of(
                        WaitingRoomErrorCode.SALE_NOT_FOUND, "There is no such sale, or it is not open yet."))
                .build();
    }
}
