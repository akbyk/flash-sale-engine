package io.github.akbyk.flashsale.inventory.api;

import io.github.akbyk.flashsale.inventory.api.dto.StockResponse;
import io.github.akbyk.flashsale.inventory.application.ReadStockService;
import io.github.akbyk.flashsale.inventory.domain.StockLevel;
import io.github.akbyk.flashsale.platform.web.error.Problems;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class StockController {

    private final ReadStockService readStock;

    StockController(ReadStockService readStock) {
        this.readStock = readStock;
    }

    @GetMapping("/api/v1/sales/{saleId}/stock")
    ResponseEntity<?> stock(@PathVariable UUID saleId) {
        Optional<StockLevel> level = readStock.read(saleId);
        if (level.isEmpty()) {
            return ResponseEntity.of(Problems.of(InventoryErrorCode.SALE_NOT_FOUND, "There is no such sale."))
                    .build();
        }
        return ResponseEntity.ok(StockResponse.from(level.get()));
    }
}
