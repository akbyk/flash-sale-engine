package io.github.akbyk.flashsale.inventory.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.inventory.application.ReservationAttempt;
import io.github.akbyk.flashsale.inventory.application.StockGate;
import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(RedisTestConfiguration.class)
class InternalReservationIT {

    private static final Instant NOW = Instant.parse("2026-12-23T12:00:00Z");

    private final MockMvcTester mvc;
    private final StockGate stockGate;
    private final StringRedisTemplate redis;
    private final UUID saleId = UUID.randomUUID();
    private final UUID buyerId = UUID.randomUUID();
    private final UUID reservationId = UUID.randomUUID();
    private final String keyPrefix = "fs:inv:{" + saleId + "}:";

    InternalReservationIT(
            @Autowired MockMvcTester mvc, @Autowired StockGate stockGate, @Autowired StringRedisTemplate redis) {
        this.mvc = mvc;
        this.stockGate = stockGate;
        this.redis = redis;
    }

    @BeforeEach
    void loadStock() {
        stockGate.arm(saleId, 5);
    }

    @AfterEach
    void cleanUp() {
        redis.delete(redis.keys(keyPrefix + "*"));
        redis.opsForSet().remove("fs:inv:sales", saleId.toString());
    }

    @Test
    void checkoutGivesFiveMinutesAndCommitSellsTheUnit() {
        reserveUntil(NOW.plusSeconds(60));

        MvcTestResult checkout = checkout(buyerId);
        assertThat(checkout).hasStatusOk();
        assertThat(checkout).bodyJson().extractingPath("$.expiresAt").isEqualTo("2026-12-23T12:05:00Z");

        assertThat(commit()).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(commit()).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(redis.opsForValue().get(keyPrefix + "committed")).isEqualTo("1");
        assertThat(redis.opsForValue().get(keyPrefix + "stock")).isEqualTo("4");
    }

    @Test
    void checkoutOfAnExpiredHoldIsRefused() {
        reserveUntil(NOW);

        assertProblem(checkout(buyerId), HttpStatus.CONFLICT, "HOLD_EXPIRED");
    }

    @Test
    void checkoutByAnotherBuyerIsRefused() {
        reserveUntil(NOW.plusSeconds(60));

        assertProblem(checkout(UUID.randomUUID()), HttpStatus.FORBIDDEN, "HOLD_NOT_OWNED");
    }

    @Test
    void unknownReservationIsNotFound() {
        assertProblem(checkout(buyerId), HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND");
        assertProblem(commit(), HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND");
    }

    private void reserveUntil(Instant expiresAt) {
        var token = new AdmissionToken(saleId, buyerId, UUID.randomUUID(), NOW.plusSeconds(60));
        stockGate.reserve(new ReservationAttempt(token, "key", reservationId, NOW, expiresAt));
    }

    private MvcTestResult checkout(UUID buyer) {
        return mvc.post().uri(path("checkout")).header("X-Buyer-Id", buyer).exchange();
    }

    private MvcTestResult commit() {
        return mvc.post().uri(path("commit")).exchange();
    }

    private String path(String action) {
        return "/internal/v1/sales/" + saleId + "/reservations/" + reservationId + "/" + action;
    }

    private static void assertProblem(MvcTestResult result, HttpStatus status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedTime {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
