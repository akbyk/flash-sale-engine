package io.github.akbyk.flashsale.orders.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.orders.FakeInventory;
import io.github.akbyk.flashsale.orders.FakeInventory.Answer;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.AlreadyOrdered;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.Ordered;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.SoldOut;
import io.github.akbyk.flashsale.platform.testsupport.PostgresTestConfiguration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@AutoConfigureMockMvc // Not used here, but lets this test share its application with CheckoutIT.
@Import({PostgresTestConfiguration.class, FakeInventory.Configuration.class})
class CheckoutConcurrencyIT {

    private static final int STOCK = 100;

    private final CheckOutService service;
    private final JdbcClient jdbc;
    private final FakeInventory inventory;
    private final UUID saleId = UUID.randomUUID();
    private final UUID buyerId = UUID.randomUUID();

    CheckoutConcurrencyIT(
            @Autowired CheckOutService service, @Autowired JdbcClient jdbc, @Autowired FakeInventory inventory) {
        this.service = service;
        this.jdbc = jdbc;
        this.inventory = inventory;
    }

    @BeforeEach
    void setUp() {
        inventory.reset();
        jdbc.sql("insert into sale_capacity (sale_id, total_stock, price_minor, currency) values (?, ?, 100, 'TRY')")
                .param(saleId)
                .param(STOCK)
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

    /** Concurrency test 4 from docs/design.md §14.2: Redis is wrong and lets 300 buyers through for 100 units. */
    @Test
    void postgresSellsExactlyTheStock() throws Exception {
        List<CheckoutResult> results =
                checkOutTogether(300, i -> new CheckoutCommand(UUID.randomUUID(), saleId, UUID.randomUUID(), "key"));

        assertThat(results).filteredOn(Ordered.class::isInstance).hasSize(STOCK);
        assertThat(results).filteredOn(SoldOut.class::isInstance).hasSize(200);
        assertOrders(STOCK);
    }

    @Test
    void oneBuyerGetsOneOrder() throws Exception {
        List<CheckoutResult> results =
                checkOutTogether(50, i -> new CheckoutCommand(buyerId, saleId, UUID.randomUUID(), "key-" + i));

        assertThat(results).filteredOn(Ordered.class::isInstance).hasSize(1);
        assertThat(results).filteredOn(AlreadyOrdered.class::isInstance).hasSize(49);
        assertOrders(1);
    }

    /** As in the real service, a sold unit counts as expired. */
    @Test
    void equalRequestsGetEqualAnswers() throws Exception {
        AtomicBoolean sold = new AtomicBoolean();
        inventory.onCheckout(call -> sold.get() ? Answer.problem(409, "HOLD_EXPIRED") : Answer.CHECKING_OUT);
        inventory.onCommit(call -> {
            sold.set(true);
            return Answer.COMMITTED;
        });
        var command = new CheckoutCommand(buyerId, saleId, UUID.randomUUID(), "key");

        List<CheckoutResult> results = checkOutTogether(50, i -> command);

        assertThat(results).hasSize(50).containsOnly(results.getFirst());
        assertThat(results.getFirst()).isInstanceOf(Ordered.class);
        assertOrders(1);
    }

    private List<CheckoutResult> checkOutTogether(int requests, IntFunction<CheckoutCommand> command) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<CheckoutResult>> futures = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < requests; i++) {
                CheckoutCommand next = command.apply(i);
                futures.add(executor.submit(() -> {
                    start.await();
                    return service.checkOut(next);
                }));
            }
            start.countDown();
        }
        List<CheckoutResult> results = new ArrayList<>();
        for (Future<CheckoutResult> future : futures) {
            results.add(future.get());
        }
        return results;
    }

    /** The counter and the rows must agree. */
    private void assertOrders(int expected) {
        assertThat(count("select committed from sale_capacity where sale_id = ?"))
                .isEqualTo(expected);
        assertThat(count("select count(distinct buyer_id) from orders where sale_id = ?"))
                .isEqualTo(expected);
        assertThat(count("select count(*) from orders where sale_id = ?")).isEqualTo(expected);
    }

    private int count(String sql) {
        return jdbc.sql(sql).param(saleId).query(Integer.class).single();
    }
}
