package io.github.akbyk.flashsale.orders.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.orders.FakeInventory;
import io.github.akbyk.flashsale.orders.FakeInventory.Answer;
import io.github.akbyk.flashsale.platform.testsupport.PostgresTestConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, FakeInventory.Configuration.class})
class CheckoutIT {

    private final MockMvcTester mvc;
    private final JdbcClient jdbc;
    private final FakeInventory inventory;
    private final UUID saleId = UUID.randomUUID();
    private final UUID buyerId = UUID.randomUUID();
    private final UUID reservationId = UUID.randomUUID();

    CheckoutIT(@Autowired MockMvcTester mvc, @Autowired JdbcClient jdbc, @Autowired FakeInventory inventory) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.inventory = inventory;
    }

    @BeforeEach
    void setUp() {
        inventory.reset();
        jdbc.sql("insert into sale_capacity (sale_id, total_stock, price_minor, currency) values (?, 2, 249900, 'TRY')")
                .param(saleId)
                .update();
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("delete from idempotency_keys where buyer_id in (select buyer_id from orders where sale_id = ?)")
                .param(saleId)
                .update();
        jdbc.sql("delete from orders where sale_id = ?").param(saleId).update();
        jdbc.sql("delete from sale_capacity where sale_id = ?").param(saleId).update();
    }

    @Test
    void turnsAReservationIntoAnOrderAtTheSalePrice() {
        String requestId = UUID.randomUUID().toString();

        MvcTestResult result = mvc.post()
                .uri("/api/v1/orders")
                .header("X-Request-Id", requestId)
                .header("X-Buyer-Id", buyerId)
                .header("Idempotency-Key", "key")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(saleId, reservationId))
                .exchange();

        assertThat(result).hasStatus(HttpStatus.ACCEPTED);
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("CONFIRMED");
        assertThat(committed()).isEqualTo(1);
        assertThat(jdbc.sql("select amount_minor || ' ' || currency from orders where reservation_id = ?")
                        .param(reservationId)
                        .query(String.class)
                        .single())
                .isEqualTo("249900 TRY");
        String path = "/internal/v1/sales/" + saleId + "/reservations/" + reservationId;
        assertThat(inventory.calls())
                .containsExactly(
                        new FakeInventory.Call(path + "/checkout", buyerId.toString(), requestId),
                        new FakeInventory.Call(path + "/commit", null, requestId));
    }

    @Test
    void repeatingARequestGivesTheSameAnswer() {
        String first = bodyOf(checkOut(buyerId, reservationId, "key"));

        assertThat(bodyOf(checkOut(buyerId, reservationId, "key"))).isEqualTo(first);

        assertThat(committed()).isEqualTo(1);
        assertThat(inventory.calls()).hasSize(2);
    }

    /** For example after a page refresh. Inventory would say "expired", because the unit is already sold. */
    @Test
    void anOrderedReservationGivesTheSameOrderForANewKey() {
        String first = bodyOf(checkOut(buyerId, reservationId, "key"));

        assertThat(bodyOf(checkOut(buyerId, reservationId, "new-key"))).isEqualTo(first);
        assertRefused(checkOut(UUID.randomUUID(), reservationId, "key"), 403, "HOLD_NOT_OWNED");

        assertThat(committed()).isEqualTo(1);
    }

    /** Both requests find no order. Then the first one buys the unit while the second one asks inventory. */
    @Test
    void anEqualRequestThatWasFasterIsNotAnExpiredHold() {
        inventory.onCheckout(call -> {
            inventory.onCheckout(second -> Answer.CHECKING_OUT);
            assertThat(checkOut(buyerId, reservationId, "key")).hasStatus(HttpStatus.ACCEPTED);
            return Answer.problem(409, "HOLD_EXPIRED");
        });

        assertThat(checkOut(buyerId, reservationId, "key")).hasStatus(HttpStatus.ACCEPTED);

        assertThat(committed()).isEqualTo(1);
    }

    @Test
    void refusesAKeyThatWasUsedForAnotherRequest() {
        checkOut(buyerId, reservationId, "key");

        assertRefused(checkOut(buyerId, UUID.randomUUID(), "key"), 422, "IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void aBuyerGetsOneOrderPerSale() {
        checkOut(buyerId, reservationId, "key");

        assertRefused(checkOut(buyerId, UUID.randomUUID(), "key-2"), 409, "ALREADY_ORDERED");

        assertThat(committed()).isEqualTo(1);
    }

    /** Redis let too many buyers through, and Postgres stops the third. Nothing of the refused order may stay. */
    @Test
    void refusesOrdersBeyondTheStock() {
        checkOut(UUID.randomUUID(), UUID.randomUUID(), "key");
        checkOut(UUID.randomUUID(), UUID.randomUUID(), "key");

        assertRefused(checkOut(buyerId, reservationId, "key"), 409, "SOLD_OUT");

        assertThat(committed()).isEqualTo(2);
        assertThat(count("select count(*) from orders where sale_id = ?", saleId))
                .isEqualTo(2);
        assertThat(count("select count(*) from idempotency_keys where buyer_id = ?", buyerId))
                .isZero();
        assertThat(inventory.calls())
                .filteredOn(call -> call.path().endsWith("/commit"))
                .hasSize(2);
    }

    @ParameterizedTest
    @CsvSource({
        "409, HOLD_EXPIRED, 409, HOLD_EXPIRED",
        "403, HOLD_NOT_OWNED, 403, HOLD_NOT_OWNED",
        "404, RESERVATION_NOT_FOUND, 404, RESERVATION_NOT_FOUND",
        "404, NOT_FOUND, 503, STOCK_UNAVAILABLE",
        "503, STOCK_UNAVAILABLE, 503, STOCK_UNAVAILABLE",
        "500, INTERNAL_ERROR, 503, STOCK_UNAVAILABLE"
    })
    void sellsNothingWhenInventoryRefuses(int status, String code, int expectedStatus, String expectedCode) {
        inventory.onCheckout(call -> Answer.problem(status, code));

        assertRefused(checkOut(buyerId, reservationId, "key"), expectedStatus, expectedCode);

        assertThat(committed()).isZero();
    }

    @Test
    void refusesASaleThatWasNeverSetUp() {
        MvcTestResult result = checkOut(buyerId, body(UUID.randomUUID(), reservationId), "key");

        assertRefused(result, 404, "SALE_NOT_FOUND");
    }

    /** The order is already saved, so the buyer has it. */
    @Test
    void keepsTheOrderWhenInventoryCannotMarkTheUnitAsSold() {
        inventory.onCommit(call -> Answer.problem(503, "STOCK_UNAVAILABLE"));

        assertThat(checkOut(buyerId, reservationId, "key")).hasStatus(HttpStatus.ACCEPTED);

        assertThat(committed()).isEqualTo(1);
    }

    @Test
    void onlyTheBuyerCanReadTheOrder() {
        checkOut(buyerId, reservationId, "key");
        UUID orderId = jdbc.sql("select id from orders where reservation_id = ?")
                .param(reservationId)
                .query(UUID.class)
                .single();

        MvcTestResult own = read(orderId, buyerId);

        assertThat(own).hasStatusOk();
        assertThat(own).bodyJson().isStrictlyEqualTo("{\"orderId\": \"" + orderId + "\", \"status\": \"CONFIRMED\"}");
        assertRefused(read(orderId, UUID.randomUUID()), 404, "ORDER_NOT_FOUND");
        assertRefused(read(UUID.randomUUID(), buyerId), 404, "ORDER_NOT_FOUND");
    }

    @Test
    void refusesInvalidRequests() {
        assertRefused(checkOut(buyerId, "{}", "key"), 422, "VALIDATION_FAILED");
        assertRefused(checkOut(buyerId, reservationId, "not a key"), 422, "VALIDATION_FAILED");
        assertThat(inventory.calls()).isEmpty();
    }

    private MvcTestResult checkOut(UUID buyer, UUID reservation, String key) {
        return checkOut(buyer, body(saleId, reservation), key);
    }

    private MvcTestResult checkOut(UUID buyer, String body, String key) {
        return mvc.post()
                .uri("/api/v1/orders")
                .header("X-Buyer-Id", buyer)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult read(UUID orderId, UUID buyer) {
        return mvc.get()
                .uri("/api/v1/orders/{orderId}", orderId)
                .header("X-Buyer-Id", buyer)
                .exchange();
    }

    private static String body(UUID saleId, UUID reservationId) {
        return "{\"saleId\": \"" + saleId + "\", \"reservationId\": \"" + reservationId + "\"}";
    }

    private static String bodyOf(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.ACCEPTED);
        try {
            return result.getResponse().getContentAsString();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void assertRefused(MvcTestResult result, int status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
        if (status == 503) {
            assertThat(result).hasHeader(HttpHeaders.RETRY_AFTER, "1");
        }
    }

    private int committed() {
        return count("select committed from sale_capacity where sale_id = ?", saleId);
    }

    private int count(String sql, UUID id) {
        return jdbc.sql(sql).param(id).query(Integer.class).single();
    }
}
