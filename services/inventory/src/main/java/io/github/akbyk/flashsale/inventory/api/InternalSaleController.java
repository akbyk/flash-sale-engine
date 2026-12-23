package io.github.akbyk.flashsale.inventory.api;

import io.github.akbyk.flashsale.inventory.api.dto.ArmRequest;
import io.github.akbyk.flashsale.inventory.api.dto.StockCheckRequest;
import io.github.akbyk.flashsale.inventory.api.dto.StockCheckResponse;
import io.github.akbyk.flashsale.inventory.application.ArmSaleService;
import io.github.akbyk.flashsale.inventory.application.ReadStockService;
import io.github.akbyk.flashsale.inventory.domain.StockCheck;
import io.github.akbyk.flashsale.platform.web.error.Problems;
import jakarta.validation.Valid;
import java.util.Optional;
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
    private final ReadStockService readStock;

    InternalSaleController(ArmSaleService armSale, ReadStockService readStock) {
        this.armSale = armSale;
        this.readStock = readStock;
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

    /** Asked by waiting-room before it lets in more buyers. A POST, because the list can be too long for a URL. */
    @PostMapping("/stock-check")
    ResponseEntity<?> checkStock(@PathVariable UUID saleId, @Valid @RequestBody StockCheckRequest request) {
        Optional<StockCheck> check = readStock.check(saleId, request.buyerIds());
        if (check.isEmpty()) {
            return ResponseEntity.of(Problems.of(InventoryErrorCode.SALE_NOT_FOUND, "There is no such sale."))
                    .build();
        }
        return ResponseEntity.ok(StockCheckResponse.from(check.get()));
    }
}
