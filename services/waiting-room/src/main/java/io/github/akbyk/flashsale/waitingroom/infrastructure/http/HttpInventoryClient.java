package io.github.akbyk.flashsale.waitingroom.infrastructure.http;

import io.github.akbyk.flashsale.waitingroom.application.InventoryClient;
import io.github.akbyk.flashsale.waitingroom.application.InventoryUnavailableException;
import io.github.akbyk.flashsale.waitingroom.domain.StockCheck;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class HttpInventoryClient implements InventoryClient {

    private final RestClient inventory;

    HttpInventoryClient(RestClient inventoryRestClient) {
        this.inventory = inventoryRestClient;
    }

    @Override
    public StockCheck check(UUID saleId, List<UUID> buyerIds) {
        try {
            Answer answer = Objects.requireNonNull(inventory
                    .post()
                    .uri("/internal/v1/sales/{saleId}/stock-check", saleId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new Question(buyerIds))
                    .retrieve()
                    .body(Answer.class));
            return new StockCheck(answer.remaining(), answer.soldOut(), answer.holders());
        } catch (RestClientException e) {
            throw new InventoryUnavailableException(e);
        }
    }

    private record Question(List<UUID> buyerIds) {}

    private record Answer(int remaining, boolean soldOut, Set<UUID> holders) {}
}
