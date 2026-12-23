package io.github.akbyk.flashsale.orders.api;

import io.github.akbyk.flashsale.orders.api.dto.CapacityRequest;
import io.github.akbyk.flashsale.orders.application.SetUpSaleService;
import io.github.akbyk.flashsale.platform.web.error.Problems;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** For other services only. The gateway does not route to {@code /internal}. */
@RestController
@RequestMapping("/internal/v1/sales/{saleId}")
class InternalSaleController {

    private final SetUpSaleService setUpSale;

    InternalSaleController(SetUpSaleService setUpSale) {
        this.setUpSale = setUpSale;
    }

    @PutMapping("/capacity")
    ResponseEntity<?> setCapacity(@PathVariable UUID saleId, @Valid @RequestBody CapacityRequest request) {
        if (setUpSale.setUp(saleId, request.toTerms())) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.of(Problems.of(
                        OrdersErrorCode.SALE_ALREADY_ARMED,
                        "This sale is already set up with a different stock or price."))
                .build();
    }
}
