package io.github.akbyk.flashsale.inventory.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.inventory.application.ReservationAttempt;
import io.github.akbyk.flashsale.inventory.application.StockGate;
import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(RedisTestConfiguration.class)
class StockCheckIT {

    private final MockMvcTester mvc;
    private final StockGate stockGate;
    private final StringRedisTemplate redis;
    private final UUID saleId = UUID.randomUUID();
    private final UUID holder = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final UUID reservationId = UUID.randomUUID();

    StockCheckIT(@Autowired MockMvcTester mvc, @Autowired StockGate stockGate, @Autowired StringRedisTemplate redis) {
        this.mvc = mvc;
        this.stockGate = stockGate;
        this.redis = redis;
    }

    @AfterEach
    void cleanUp() {
        redis.delete(redis.keys("fs:inv:{" + saleId + "}:*"));
        redis.opsForSet().remove("fs:inv:sales", saleId.toString());
    }

    @Test
    void namesTheBuyersWithAHeldOrASoldUnit() {
        stockGate.arm(saleId, 1);
        assertAnswer("{\"remaining\": 1, \"soldOut\": false, \"holders\": []}");

        Instant now = Instant.now();
        var token = new AdmissionToken(saleId, holder, UUID.randomUUID(), now.plusSeconds(60));
        stockGate.reserve(new ReservationAttempt(token, "key", reservationId, now, now.plusSeconds(60)));
        assertAnswer("{\"remaining\": 0, \"soldOut\": false, \"holders\": [\"" + holder + "\"]}");

        stockGate.commit(saleId, reservationId);
        assertAnswer("{\"remaining\": 0, \"soldOut\": true, \"holders\": [\"" + holder + "\"]}");
    }

    @Test
    void anUnknownSaleIsNotFound() {
        assertProblem(check("{\"buyerIds\": []}"), HttpStatus.NOT_FOUND, "SALE_NOT_FOUND");
    }

    @Test
    void theListIsRequired() {
        assertProblem(check("{}"), HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_FAILED");
    }

    private void assertAnswer(String expected) {
        MvcTestResult result = check("{\"buyerIds\": [\"" + other + "\", \"" + holder + "\"]}");
        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().isStrictlyEqualTo(expected);
    }

    private MvcTestResult check(String body) {
        return mvc.post()
                .uri("/internal/v1/sales/{saleId}/stock-check", saleId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private static void assertProblem(MvcTestResult result, HttpStatus status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
    }
}
