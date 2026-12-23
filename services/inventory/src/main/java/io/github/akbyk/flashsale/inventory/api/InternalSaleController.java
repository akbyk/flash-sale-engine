package io.github.akbyk.flashsale.inventory.api;

import io.github.akbyk.flashsale.inventory.api.dto.ArmRequest;
import io.github.akbyk.flashsale.inventory.application.ArmSaleService;
import io.github.akbyk.flashsale.platform.web.error.Problems;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** For other services only. The gateway does not route to {@code /internal}. */
@RestController
@RequestMapping("/internal/v1/sales/{saleId}")
class InternalSaleController {

    private final ArmSaleService armSale;

    InternalSaleController(ArmSaleService armSale) {
        this.armSale = armSale;
    }

    @PostMapping("/arm")
    ResponseEntity<?> arm(@PathVariable UUID saleId, @Valid @RequestBody ArmRequest request) {
        return switch (armSale.arm(saleId, request.total())) {
            case ARMED -> ResponseEntity.noContent().build();
            case DIFFERENT_TOTAL ->
                ResponseEntity.of(Problems.of(
                                InventoryErrorCode.SALE_ALREADY_ARMED,
                                "This sale is already loaded with a different total."))
                        .build();
        };
    }
}
