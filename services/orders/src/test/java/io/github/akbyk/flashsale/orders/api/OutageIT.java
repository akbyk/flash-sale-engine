package io.github.akbyk.flashsale.orders.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.orders.FakeInventory;
import io.github.akbyk.flashsale.orders.FakeInventory.Answer;
import io.github.akbyk.flashsale.platform.testsupport.PostgresTestConfiguration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Other systems hang, which is harder than a refused connection: without timeouts, buyers would wait forever. */
@SpringBootTest(
        properties = {
            "flashsale.orders.inventory-timeout=1s",
            "spring.datasource.hikari.connection-timeout=2000",
            "spring.datasource.hikari.validation-timeout=1000",
            "spring.datasource.hikari.data-source-properties.socketTimeout=2"
        })
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, FakeInventory.Configuration.class})
class OutageIT {

    private final MockMvcTester mvc;
    private final JdbcClient jdbc;
    private final FakeInventory inventory;
    private final PostgreSQLContainer postgres;
    private final CountDownLatch testIsOver = new CountDownLatch(1);
    private final UUID saleId = UUID.randomUUID();
    private final UUID buyerId = UUID.randomUUID();
    private final UUID reservationId = UUID.randomUUID();
    private boolean paused;

    OutageIT(
            @Autowired MockMvcTester mvc,
            @Autowired JdbcClient jdbc,
            @Autowired FakeInventory inventory,
            @Autowired PostgreSQLContainer postgres) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.inventory = inventory;
        this.postgres = postgres;
    }

    @BeforeEach
    void setUp() {
        inventory.reset();
        jdbc.sql("insert into sale_capacity (sale_id, total_stock, price_minor, currency) values (?, 1, 100, 'TRY')")
                .param(saleId)
                .update();
    }

    @AfterEach
    void cleanUp() {
        testIsOver.countDown();
        resumePostgres();
        jdbc.sql("delete from idempotency_keys where buyer_id = ?")
                .param(buyerId)
                .update();
        jdbc.sql("delete from orders where sale_id = ?").param(saleId).update();
        jdbc.sql("delete from sale_capacity where sale_id = ?").param(saleId).update();
    }

    @Test
    void postgresHangs() {
        pausePostgres();

        assertUnavailable(checkOut(), "ORDERS_UNAVAILABLE");
        assertUnavailable(
                mvc.get()
                        .uri("/api/v1/orders/{orderId}", UUID.randomUUID())
                        .header("X-Buyer-Id", buyerId)
                        .exchange(),
                "ORDERS_UNAVAILABLE");
        assertThat(inventory.calls()).isEmpty();
        assertThat(mvc.get().uri("/actuator/health/readiness")).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(mvc.get().uri("/actuator/health/liveness")).hasStatusOk();
    }

    /** The worst moment: inventory has started the checkout, but the order cannot be saved. */
    @Test
    void postgresHangsInTheMiddleAndTheBuyerTriesAgain() {
        inventory.onCheckout(call -> {
            pausePostgres();
            return Answer.CHECKING_OUT;
        });
        assertUnavailable(checkOut(), "ORDERS_UNAVAILABLE");
        assertThat(inventory.calls()).hasSize(1); // The unit must not be marked as sold.

        resumePostgres();
        inventory.reset();

        assertOrderedOnce();
    }

    @Test
    void inventoryHangsAndTheBuyerTriesAgain() {
        inventory.onCheckout(hang(Answer.CHECKING_OUT));
        assertUnavailable(checkOut(), "STOCK_UNAVAILABLE");

        inventory.reset();

        assertOrderedOnce();
    }

    /** The order is already saved, so the buyer must not see the problem. */
    @Test
    void inventoryHangsAfterTheOrder() {
        inventory.onCommit(hang(Answer.COMMITTED));

        assertOrderedOnce();
    }

    private void assertOrderedOnce() {
        assertThat(checkOut()).hasStatus(HttpStatus.ACCEPTED);
        assertThat(jdbc.sql("select committed from sale_capacity where sale_id = ?")
                        .param(saleId)
                        .query(Integer.class)
                        .single())
                .isEqualTo(1);
    }

    private static void assertUnavailable(MvcTestResult result, String code) {
        assertThat(result).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(result).hasHeader(HttpHeaders.RETRY_AFTER, "1");
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
    }

    private MvcTestResult checkOut() {
        return mvc.post()
                .uri("/api/v1/orders")
                .header("X-Buyer-Id", buyerId)
                .header("Idempotency-Key", "key")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"saleId\": \"" + saleId + "\", \"reservationId\": \"" + reservationId + "\"}")
                .exchange();
    }

    private Function<FakeInventory.Call, Answer> hang(Answer lateAnswer) {
        return call -> {
            try {
                testIsOver.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return lateAnswer;
        };
    }

    /** Freezes the container: connections stay open, but nobody answers. */
    private void pausePostgres() {
        postgres.getDockerClient().pauseContainerCmd(postgres.getContainerId()).exec();
        paused = true;
    }

    private void resumePostgres() {
        if (paused) {
            postgres.getDockerClient()
                    .unpauseContainerCmd(postgres.getContainerId())
                    .exec();
            paused = false;
        }
    }
}
