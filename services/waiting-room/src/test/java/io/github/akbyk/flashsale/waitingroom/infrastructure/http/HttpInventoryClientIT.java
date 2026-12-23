package io.github.akbyk.flashsale.waitingroom.infrastructure.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.sun.net.httpserver.HttpServer;
import io.github.akbyk.flashsale.waitingroom.application.InventoryUnavailableException;
import io.github.akbyk.flashsale.waitingroom.domain.StockCheck;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.client.RestClient;

/** Against a small real HTTP server. The bodies must stay equal to the ones of the real inventory. */
class HttpInventoryClientIT {

    private final UUID saleId = UUID.randomUUID();
    private final UUID buyerId = UUID.randomUUID();
    private final BlockingQueue<String> requests = new LinkedBlockingQueue<>();
    private HttpServer server;
    private HttpInventoryClient client;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
        client = new HttpInventoryClient(
                RestClient.create("http://localhost:" + server.getAddress().getPort()));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void asksForTheStockAndTheHolders() {
        answer(200, "{\"remaining\": 7, \"soldOut\": false, \"holders\": [\"" + buyerId + "\"]}");

        assertThat(client.check(saleId, List.of(buyerId))).isEqualTo(new StockCheck(7, false, Set.of(buyerId)));

        assertThat(requests)
                .containsExactly(
                        "POST /internal/v1/sales/" + saleId + "/stock-check {\"buyerIds\":[\"" + buyerId + "\"]}");
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "404 | {\"code\": \"SALE_NOT_FOUND\"}",
                "503 | {\"code\": \"STOCK_UNAVAILABLE\"}",
                "200 | this is not JSON",
                "200 | {}"
            })
    void anythingElseIsNotAnAnswer(int status, String body) {
        answer(status, body);

        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.check(saleId, List.of()));
    }

    @Test
    void anUnreachableInventoryIsNotAnAnswer() {
        server.stop(0);

        assertThatExceptionOfType(InventoryUnavailableException.class)
                .isThrownBy(() -> client.check(saleId, List.of()));
    }

    private void answer(int status, String body) {
        server.createContext("/", exchange -> {
            try (exchange) {
                requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                        + new String(exchange.getRequestBody().readAllBytes()));
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length());
                exchange.getResponseBody().write(body.getBytes());
            }
        });
    }
}
