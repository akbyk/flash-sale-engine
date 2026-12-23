package io.github.akbyk.flashsale.inventory.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import io.github.akbyk.flashsale.platform.security.AdmissionTokens;
import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(RedisTestConfiguration.class)
class ReservationIT {

    private static final Instant NOW = Instant.parse("2026-12-23T12:00:00Z");

    private final MockMvcTester mvc;
    private final StringRedisTemplate redis;
    private final AdmissionTokens tokens;
    private final UUID saleId = UUID.randomUUID();
    private final UUID buyerId = UUID.randomUUID();
    private final String keyPrefix = "fs:inv:{" + saleId + "}:";

    ReservationIT(
            @Autowired MockMvcTester mvc, @Autowired StringRedisTemplate redis, @Autowired AdmissionTokens tokens) {
        this.mvc = mvc;
        this.redis = redis;
        this.tokens = tokens;
    }

    @BeforeEach
    void loadFiveUnits() {
        setCounters(5, 0);
    }

    @AfterEach
    void cleanUp() {
        redis.delete(redis.keys(keyPrefix + "*"));
    }

    @Test
    void reservesAUnitForSixtySeconds() {
        MvcTestResult result = reserve(buyerId, token(), "key");

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.expiresAt").isEqualTo("2026-12-23T12:01:00Z");
        String reservationId = redis.opsForValue().get(keyPrefix + "buyer:" + buyerId);
        assertThat(result).bodyJson().extractingPath("$.reservationId").isEqualTo(reservationId);
        assertStock(4);
    }

    @Test
    void repeatedRequestGetsTheSameAnswer() throws Exception {
        String token = token();
        String first = reserve(buyerId, token, "key").getResponse().getContentAsString();

        MvcTestResult second = reserve(buyerId, token, "key");

        assertThat(second).hasStatus(HttpStatus.CREATED).bodyText().isEqualTo(first);
        assertStock(4);
    }

    @Test
    void buyerWithAUnitLearnsItsId() {
        reserve(buyerId, token(), "key");
        String reservationId = redis.opsForValue().get(keyPrefix + "buyer:" + buyerId);

        MvcTestResult result = reserve(buyerId, token(), "other-key");

        assertProblem(result, HttpStatus.CONFLICT, "ALREADY_RESERVED");
        assertThat(result).bodyJson().extractingPath("$.reservationId").isEqualTo(reservationId);
        assertStock(4);
    }

    @Test
    void refusesEveryTokenThatIsNotForThisBuyerAndSale() {
        UUID other = UUID.randomUUID();
        String valid = token();

        assertNotAdmitted(reserve(buyerId, null, "key"));
        assertNotAdmitted(reserve(buyerId, "", "key"));
        assertNotAdmitted(reserve(buyerId, "x" + valid, "key"));
        assertNotAdmitted(reserve(other, valid, "key"));
        assertNotAdmitted(reserve(buyerId, token(other, buyerId, NOW.plusSeconds(60)), "key"));
        assertNotAdmitted(reserve(buyerId, token(saleId, buyerId, NOW.minusSeconds(2)), "key"));
        assertStock(5);
    }

    @Test
    void refusesAUsedToken() {
        String token = token();
        reserve(buyerId, token, "key");
        redis.delete(keyPrefix + "buyer:" + buyerId); // As if the buyer had given the unit back.

        assertNotAdmitted(reserve(buyerId, token, "other-key"));
        assertStock(4);
    }

    @Test
    void whenAllUnitsAreHeldTheBuyerMayTryAgain() {
        setCounters(0, 4);

        MvcTestResult result = reserve(buyerId, token(), "key");

        assertProblem(result, HttpStatus.CONFLICT, "ALL_UNITS_HELD");
        assertThat(result).hasHeader(HttpHeaders.RETRY_AFTER, "1");
    }

    @Test
    void soldOutIsFinal() {
        setCounters(0, 5);

        MvcTestResult result = reserve(buyerId, token(), "key");

        assertProblem(result, HttpStatus.CONFLICT, "SOLD_OUT");
        assertThat(result).doesNotContainHeader(HttpHeaders.RETRY_AFTER);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "has space",
                "colon:",
                "{brace}",
                "a1234567890123456789012345678901234567890123456789012345678901234"
            })
    void refusesAnIdempotencyKeyThatIsUnsafeInARedisKey(String key) {
        assertProblem(reserve(buyerId, token(), key), HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_FAILED");
        assertStock(5);
    }

    @Test
    void requiresBuyerAndIdempotencyKey() {
        var withoutKey = mvc.post().uri(path()).header("X-Buyer-Id", buyerId).header("Admission-Token", token());
        var withoutBuyer =
                mvc.post().uri(path()).header("Idempotency-Key", "key").header("Admission-Token", token());

        assertProblem(withoutKey.exchange(), HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST");
        assertProblem(withoutBuyer.exchange(), HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST");
        assertStock(5);
    }

    @Test
    void aReturnedUnitIsBackInStockAndTheBuyerMayReserveAgain() {
        reserve(buyerId, token(), "key");
        String reservationId = redis.opsForValue().get(keyPrefix + "buyer:" + buyerId);
        assertStockLevel(4, 1);

        assertThat(giveBack(buyerId, reservationId)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(giveBack(buyerId, reservationId)).hasStatus(HttpStatus.NO_CONTENT);

        assertStockLevel(5, 0);
        assertThat(reserve(buyerId, token(), "other-key")).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void cannotReturnAUnitDuringTheCheckoutOrOfAnotherBuyer() {
        reserve(buyerId, token(), "key");
        String reservationId = redis.opsForValue().get(keyPrefix + "buyer:" + buyerId);

        assertProblem(giveBack(UUID.randomUUID(), reservationId), HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND");
        redis.opsForHash().put(keyPrefix + "hold:" + reservationId, "state", "CHECKING_OUT");
        assertProblem(giveBack(buyerId, reservationId), HttpStatus.CONFLICT, "CHECKOUT_STARTED");

        assertStockLevel(4, 1);
    }

    @Test
    void stockOfAnUnknownSaleIsNotFound() {
        assertProblem(
                mvc.get().uri("/api/v1/sales/{saleId}/stock", UUID.randomUUID()).exchange(),
                HttpStatus.NOT_FOUND,
                "SALE_NOT_FOUND");
    }

    private void assertStockLevel(int remaining, int held) {
        assertThat(mvc.get().uri("/api/v1/sales/{saleId}/stock", saleId))
                .hasStatusOk()
                .bodyJson()
                .isStrictlyEqualTo("""
                        {"remaining": %d, "held": %d, "committed": 0, "total": 5, "soldOut": false}
                        """.formatted(remaining, held));
    }

    private MvcTestResult giveBack(UUID buyer, String reservationId) {
        return mvc.delete()
                .uri(path() + "/" + reservationId)
                .header("X-Buyer-Id", buyer)
                .exchange();
    }

    private MvcTestResult reserve(UUID buyer, String token, String idempotencyKey) {
        var request = mvc.post().uri(path()).header("X-Buyer-Id", buyer).header("Idempotency-Key", idempotencyKey);
        return (token == null ? request : request.header("Admission-Token", token)).exchange();
    }

    private String path() {
        return "/api/v1/sales/" + saleId + "/reservations";
    }

    private String token() {
        return token(saleId, buyerId, NOW.plusSeconds(60));
    }

    private String token(UUID sale, UUID buyer, Instant expiresAt) {
        return tokens.sign(new AdmissionToken(sale, buyer, UUID.randomUUID(), expiresAt));
    }

    private void setCounters(int stock, int committed) {
        redis.opsForValue()
                .multiSet(Map.of(
                        keyPrefix + "stock", "" + stock,
                        keyPrefix + "total", "5",
                        keyPrefix + "committed", "" + committed));
    }

    private void assertStock(int expected) {
        assertThat(redis.opsForValue().get(keyPrefix + "stock")).isEqualTo("" + expected);
    }

    private static void assertNotAdmitted(MvcTestResult result) {
        assertProblem(result, HttpStatus.FORBIDDEN, "NOT_ADMITTED");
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
