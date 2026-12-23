package io.github.akbyk.flashsale.inventory.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.akbyk.flashsale.inventory.domain.CheckoutResult;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult.Held;
import io.github.akbyk.flashsale.inventory.domain.StockLevel;
import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(webEnvironment = WebEnvironment.NONE, properties = "flashsale.inventory.sweep-interval=100ms")
@Import(RedisTestConfiguration.class)
@DirtiesContext // Stops the fast sweeper, which would otherwise keep running during other tests.
class HoldExpiryIT {

    private final StockGate stockGate;
    private final StringRedisTemplate redis;
    private final UUID saleId = UUID.randomUUID();
    private final String keyPrefix = "fs:inv:{" + saleId + "}:";

    HoldExpiryIT(@Autowired StockGate stockGate, @Autowired StringRedisTemplate redis) {
        this.stockGate = stockGate;
        this.redis = redis;
    }

    @AfterEach
    void cleanUp() {
        redis.opsForSet().remove("fs:inv:sales", saleId.toString());
        redis.delete(redis.keys(keyPrefix + "*"));
    }

    /** More than one batch, and nobody calls the sweeper: the schedule has to do it. */
    @Test
    void theScheduledSweeperReturnsAllExpiredUnits() {
        int expired = ExpireHoldsService.BATCH_SIZE + 50;
        stockGate.arm(saleId, expired + 1);
        Instant now = Instant.now();
        for (int i = 0; i < expired; i++) {
            reserve(now, now.plusMillis(1));
        }
        reserve(now, now.plusSeconds(3600));

        await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() ->
                        assertThat(stockGate.stockLevel(saleId)).contains(new StockLevel(expired + 1, expired, 1, 0)));
    }

    /**
     * Concurrency test 5 from docs/design.md §14.2. Every hold expires in the same millisecond. Its checkout
     * arrives one millisecond earlier by the clock, but at the same moment as four sweepers.
     */
    @Test
    void everyHoldIsEitherCheckedOutOrReleased() throws Exception {
        int units = 1_000;
        stockGate.arm(saleId, units);
        // In the future, so the scheduled sweeper leaves these holds alone.
        Instant expiry = Instant.now().plusSeconds(3600);
        List<Hold> holds = new ArrayList<>();
        for (int i = 0; i < units; i++) {
            holds.add(reserve(expiry.minusSeconds(60), expiry));
        }

        CountDownLatch start = new CountDownLatch(1);
        List<Future<CheckoutResult>> checkouts = new ArrayList<>();
        List<Future<Integer>> sweepers = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Hold hold : holds) {
                checkouts.add(executor.submit(() -> {
                    start.await();
                    return stockGate.checkOut(
                            saleId, hold.id(), hold.buyerId(), expiry.minusMillis(1), expiry.plusSeconds(300));
                }));
            }
            for (int i = 0; i < 4; i++) {
                sweepers.add(executor.submit(() -> {
                    start.await();
                    int total = 0;
                    int released;
                    do {
                        released = stockGate.releaseExpired(saleId, expiry, 5);
                        total += released;
                    } while (released > 0);
                    return total;
                }));
            }
            start.countDown();
        }

        int checkedOut = 0;
        for (int i = 0; i < units; i++) {
            boolean success = checkouts.get(i).get() instanceof CheckoutResult.CheckingOut;
            assertThat(redis.opsForHash().get(keyPrefix + "hold:" + holds.get(i).id(), "state"))
                    .isEqualTo(success ? "CHECKING_OUT" : "RELEASED");
            checkedOut += success ? 1 : 0;
        }
        int released = 0;
        for (Future<Integer> sweeper : sweepers) {
            released += sweeper.get();
        }
        assertThat(released).isEqualTo(units - checkedOut);
        assertThat(stockGate.stockLevel(saleId)).contains(new StockLevel(units, released, checkedOut, 0));
    }

    private Hold reserve(Instant now, Instant holdExpiresAt) {
        UUID buyerId = UUID.randomUUID();
        var token = new AdmissionToken(saleId, buyerId, UUID.randomUUID(), now.plusSeconds(60));
        var result = stockGate.reserve(new ReservationAttempt(token, "key", UUID.randomUUID(), now, holdExpiresAt));
        return new Hold(((Held) result).reservationId(), buyerId);
    }

    private record Hold(UUID id, UUID buyerId) {}
}
