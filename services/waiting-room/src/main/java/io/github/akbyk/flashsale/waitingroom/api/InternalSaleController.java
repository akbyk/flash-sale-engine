package io.github.akbyk.flashsale.waitingroom.api;

import io.github.akbyk.flashsale.platform.web.error.Problems;
import io.github.akbyk.flashsale.waitingroom.application.SaleQueueService;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** For other services only. The gateway does not route to {@code /internal}. */
@RestController
@RequestMapping("/internal/v1/sales/{saleId}")
class InternalSaleController {

    private final SaleQueueService saleQueue;

    InternalSaleController(SaleQueueService saleQueue) {
        this.saleQueue = saleQueue;
    }

    @PostMapping("/open")
    ResponseEntity<?> open(@PathVariable UUID saleId) {
        return saleQueue.open(saleId)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.of(Problems.of(
                                WaitingRoomErrorCode.SALE_NOT_LIVE, "This sale has ended and cannot open again."))
                        .build();
    }

    @PostMapping("/close")
    ResponseEntity<?> close(@PathVariable UUID saleId) {
        return saleQueue.close(saleId)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.of(Problems.of(WaitingRoomErrorCode.SALE_NOT_FOUND, "This sale was never opened."))
                        .build();
    }
}
