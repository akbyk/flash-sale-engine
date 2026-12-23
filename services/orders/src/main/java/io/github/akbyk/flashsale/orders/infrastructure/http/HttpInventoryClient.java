package io.github.akbyk.flashsale.orders.infrastructure.http;

import io.github.akbyk.flashsale.orders.application.InventoryClient;
import io.github.akbyk.flashsale.orders.application.InventoryUnavailableException;
import io.github.akbyk.flashsale.platform.web.request.MdcKeys;
import io.github.akbyk.flashsale.platform.web.request.RequestHeaders;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse;
import org.springframework.web.client.RestClientException;

@Component
class HttpInventoryClient implements InventoryClient {

    private static final String RESERVATION = "/internal/v1/sales/{saleId}/reservations/{reservationId}";

    private final RestClient inventory;

    HttpInventoryClient(RestClient inventoryRestClient) {
        this.inventory = inventoryRestClient;
    }

    @Override
    public HoldCheckout checkOut(UUID saleId, UUID reservationId, UUID buyerId) {
        try {
            return inventory
                    .post()
                    .uri(RESERVATION + "/checkout", saleId, reservationId)
                    .header(RequestHeaders.BUYER_ID, buyerId.toString())
                    .headers(HttpInventoryClient::passRequestId)
                    .exchange((request, response) -> response.getStatusCode().isSameCodeAs(HttpStatus.OK)
                            ? HoldCheckout.CHECKING_OUT
                            : refusal(response));
        } catch (RestClientException e) {
            throw new InventoryUnavailableException(e);
        }
    }

    @Override
    public void commit(UUID saleId, UUID reservationId) {
        try {
            inventory
                    .post()
                    .uri(RESERVATION + "/commit", saleId, reservationId)
                    .headers(HttpInventoryClient::passRequestId)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new InventoryUnavailableException(e);
        }
    }

    /** Reads the error code, not only the status: a 404 can also mean that the address is wrong. */
    private static HoldCheckout refusal(ConvertibleClientHttpResponse response) throws IOException {
        Problem problem = response.bodyTo(Problem.class);
        String code = problem == null ? null : problem.code();
        return switch (code) {
            case "HOLD_EXPIRED" -> HoldCheckout.HOLD_EXPIRED;
            case "HOLD_NOT_OWNED" -> HoldCheckout.HOLD_NOT_OWNED;
            case "RESERVATION_NOT_FOUND" -> HoldCheckout.RESERVATION_NOT_FOUND;
            case null, default ->
                throw new InventoryUnavailableException(
                        "Inventory answered " + response.getStatusCode().value() + " with code " + code);
        };
    }

    private static void passRequestId(HttpHeaders headers) {
        String requestId = MDC.get(MdcKeys.REQUEST_ID);
        if (requestId != null) {
            headers.set(RequestHeaders.REQUEST_ID, requestId);
        }
    }

    /** The part of the error body that matters here. */
    private record Problem(String code) {}
}
