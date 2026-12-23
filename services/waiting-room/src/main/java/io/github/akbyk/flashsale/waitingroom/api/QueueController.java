package io.github.akbyk.flashsale.waitingroom.api;

import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import io.github.akbyk.flashsale.platform.web.error.Problems;
import io.github.akbyk.flashsale.platform.web.request.RequestHeaders;
import io.github.akbyk.flashsale.waitingroom.application.QueueService;
import io.github.akbyk.flashsale.waitingroom.domain.JoinResult;
import io.github.akbyk.flashsale.waitingroom.domain.QueuePlace;
import io.github.akbyk.flashsale.waitingroom.domain.QueueStatus;
import java.util.UUID;
import org.springframework.http.CacheControl;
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
    private final QueueResponses responses;
    private final QueueStreams streams;

    QueueController(QueueService queue, QueueResponses responses, QueueStreams streams) {
        this.queue = queue;
        this.responses = responses;
        this.streams = streams;
    }

    @PostMapping
    ResponseEntity<?> join(@PathVariable UUID saleId, @RequestHeader(RequestHeaders.BUYER_ID) UUID buyerId) {
        return switch (queue.join(saleId, buyerId)) {
            case JoinResult.Joined(QueuePlace place) ->
                ResponseEntity.accepted().body(responses.waiting(place));
            case JoinResult.AlreadyAdmitted(AdmissionToken admission) ->
                ResponseEntity.ok(responses.admitted(admission));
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
        QueueStatus status = queue.status(saleId, buyerId);
        return status instanceof QueueStatus.SaleNotFound ? saleNotFound() : ResponseEntity.ok(responses.of(status));
    }

    /**
     * The first status is read here, so an unknown sale or a missing Redis gets a normal error response. For the same
     * reason there is no {@code produces} here: it would forbid Spring to write that error as JSON.
     */
    @GetMapping("/me/stream")
    ResponseEntity<?> stream(@PathVariable UUID saleId, @RequestHeader(RequestHeaders.BUYER_ID) UUID buyerId) {
        QueueStatus status = queue.status(saleId, buyerId);
        return status instanceof QueueStatus.SaleNotFound
                ? saleNotFound()
                : ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(streams.open(saleId, buyerId, status));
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
