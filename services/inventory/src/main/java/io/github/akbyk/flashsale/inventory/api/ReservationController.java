package io.github.akbyk.flashsale.inventory.api;

import io.github.akbyk.flashsale.inventory.api.dto.ReservationResponse;
import io.github.akbyk.flashsale.inventory.application.ReleaseHoldService;
import io.github.akbyk.flashsale.inventory.application.ReserveUnitService;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult.AllUnitsHeld;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult.AlreadyReserved;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult.Held;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult.NotAdmitted;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult.SoldOut;
import io.github.akbyk.flashsale.platform.web.error.Problems;
import io.github.akbyk.flashsale.platform.web.request.RequestHeaders;
import jakarta.validation.constraints.Pattern;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/sales/{saleId}/reservations")
class ReservationController {

    private static final String RETRY_AFTER_SECONDS = "1";

    private final ReserveUnitService reserveUnit;
    private final ReleaseHoldService releaseHold;

    ReservationController(ReserveUnitService reserveUnit, ReleaseHoldService releaseHold) {
        this.reserveUnit = reserveUnit;
        this.releaseHold = releaseHold;
    }

    /**
     * @param buyerId set by the gateway, which removes this header from outside requests
     * @param idempotencyKey becomes part of a Redis key, so its length and characters are limited
     */
    @PostMapping
    ResponseEntity<?> reserve(
            @PathVariable UUID saleId,
            @RequestHeader(RequestHeaders.BUYER_ID) UUID buyerId,
            @RequestHeader("Admission-Token") Optional<String> admissionToken,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String idempotencyKey) {
        return switch (reserveUnit.reserve(saleId, buyerId, admissionToken, idempotencyKey)) {
            case Held held -> ResponseEntity.status(HttpStatus.CREATED).body(ReservationResponse.from(held));
            case AlreadyReserved(UUID reservationId) -> {
                ProblemDetail problem =
                        Problems.of(InventoryErrorCode.ALREADY_RESERVED, "You already have a unit in this sale.");
                problem.setProperty("reservationId", reservationId);
                yield ResponseEntity.of(problem).build();
            }
            case NotAdmitted() ->
                ResponseEntity.of(Problems.of(
                                InventoryErrorCode.NOT_ADMITTED, "A valid, unused admission token is required."))
                        .build();
            case AllUnitsHeld() ->
                ResponseEntity.of(Problems.of(
                                InventoryErrorCode.ALL_UNITS_HELD, "No unit is free right now, but one may come back."))
                        .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
                        .build();
            case SoldOut() ->
                ResponseEntity.of(Problems.of(InventoryErrorCode.SOLD_OUT, "Every unit of this sale is sold."))
                        .build();
        };
    }

    @DeleteMapping("/{reservationId}")
    ResponseEntity<?> giveBack(
            @PathVariable UUID saleId,
            @PathVariable UUID reservationId,
            @RequestHeader(RequestHeaders.BUYER_ID) UUID buyerId) {
        return switch (releaseHold.giveBack(saleId, reservationId, buyerId)) {
            case RELEASED, ALREADY_RELEASED -> ResponseEntity.noContent().build();
            case CHECKOUT_STARTED ->
                ResponseEntity.of(Problems.of(
                                InventoryErrorCode.CHECKOUT_STARTED,
                                "The unit is already being paid for and cannot be given back."))
                        .build();
            case NOT_FOUND ->
                ResponseEntity.of(Problems.of(
                                InventoryErrorCode.RESERVATION_NOT_FOUND, "You have no such reservation in this sale."))
                        .build();
        };
    }
}
