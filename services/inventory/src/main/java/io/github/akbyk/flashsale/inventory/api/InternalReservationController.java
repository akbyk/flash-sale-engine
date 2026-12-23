package io.github.akbyk.flashsale.inventory.api;

import io.github.akbyk.flashsale.inventory.api.dto.CheckoutResponse;
import io.github.akbyk.flashsale.inventory.application.CheckOutHoldService;
import io.github.akbyk.flashsale.inventory.application.CommitHoldService;
import io.github.akbyk.flashsale.inventory.domain.CheckoutResult.CheckingOut;
import io.github.akbyk.flashsale.inventory.domain.CheckoutResult.HoldExpired;
import io.github.akbyk.flashsale.inventory.domain.CheckoutResult.NotFound;
import io.github.akbyk.flashsale.inventory.domain.CheckoutResult.NotOwned;
import io.github.akbyk.flashsale.platform.web.error.Problems;
import io.github.akbyk.flashsale.platform.web.request.RequestHeaders;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** For the orders service only. The gateway does not route to {@code /internal}. */
@RestController
@RequestMapping("/internal/v1/sales/{saleId}/reservations/{reservationId}")
class InternalReservationController {

    private final CheckOutHoldService checkOutHold;
    private final CommitHoldService commitHold;

    InternalReservationController(CheckOutHoldService checkOutHold, CommitHoldService commitHold) {
        this.checkOutHold = checkOutHold;
        this.commitHold = commitHold;
    }

    @PostMapping("/checkout")
    ResponseEntity<?> checkOut(
            @PathVariable UUID saleId,
            @PathVariable UUID reservationId,
            @RequestHeader(RequestHeaders.BUYER_ID) UUID buyerId) {
        return switch (checkOutHold.checkOut(saleId, reservationId, buyerId)) {
            case CheckingOut(Instant expiresAt) -> ResponseEntity.ok(new CheckoutResponse(expiresAt));
            case HoldExpired() -> problem(InventoryErrorCode.HOLD_EXPIRED, "The reservation has ended.");
            case NotOwned() -> problem(InventoryErrorCode.HOLD_NOT_OWNED, "The reservation belongs to another buyer.");
            case NotFound() -> notFound();
        };
    }

    @PostMapping("/commit")
    ResponseEntity<?> commit(@PathVariable UUID saleId, @PathVariable UUID reservationId) {
        return switch (commitHold.commit(saleId, reservationId)) {
            case COMMITTED -> ResponseEntity.noContent().build();
            case NOT_FOUND -> notFound();
        };
    }

    private static ResponseEntity<?> notFound() {
        return problem(InventoryErrorCode.RESERVATION_NOT_FOUND, "There is no such reservation in this sale.");
    }

    private static ResponseEntity<?> problem(InventoryErrorCode code, String detail) {
        return ResponseEntity.of(Problems.of(code, detail)).build();
    }
}
