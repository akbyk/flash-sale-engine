package io.github.akbyk.flashsale.inventory.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.inventory.domain.ReservationResult;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult.AllUnitsHeld;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult.AlreadyReserved;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult.Held;
import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import io.github.akbyk.flashsale.platform.security.AdmissionTokens;
import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

/** Concurrency tests 1 to 3 from docs/design.md §14.2. They are the proof that nothing is oversold. */
@SpringBootTest(webEnvironment = WebEnvironment.NONE)
@Import(RedisTestConfiguration.class)
class ReservationConcurrencyIT {

    private static final int STOCK = 100;

    private final ReserveUnitService service;
    private final AdmissionTokens tokens;
    private final StringRedisTemplate redis;
    private final UUID saleId = UUID.randomUUID();
    private final String keyPrefix = "fs:inv:{" + saleId + "}:";

    ReservationConcurrencyIT(
            @Autowired ReserveUnitService service,
            @Autowired AdmissionTokens tokens,
            @Autowired StringRedisTemplate redis) {
        this.service = service;
        this.tokens = tokens;
        this.redis = redis;
    }

    @BeforeEach
    void loadStock(@Autowired ArmSaleService armSale) {
        armSale.arm(saleId, STOCK);
    }

    @AfterEach
    void cleanUp() {
        redis.delete(redis.keys(keyPrefix + "*"));
        redis.opsForSet().remove("fs:inv:sales", saleId.toString());
    }

    @Test
    void raceForLastUnits() throws Exception {
        List<ReservationResult> results = race(2_000, i -> {
            UUID buyer = UUID.randomUUID();
            Optional<String> token = tokenFor(buyer);
            return () -> service.reserve(saleId, buyer, token, "key");
        });

        assertThat(results).filteredOn(Held.class::isInstance).hasSize(STOCK).doesNotHaveDuplicates();
        assertThat(results).filteredOn(AllUnitsHeld.class::isInstance).hasSize(1_900);
        assertUnitsTaken(STOCK);
        assertThat(redis.keys(keyPrefix + "buyer:*")).hasSize(STOCK);
    }

    @Test
    void oneBuyerWithManyRequestsGetsOneUnit() throws Exception {
        UUID buyer = UUID.randomUUID();
        List<ReservationResult> results = race(50, i -> {
            Optional<String> token = tokenFor(buyer);
            return () -> service.reserve(saleId, buyer, token, "key-" + i);
        });

        List<Held> held = results.stream()
                .filter(Held.class::isInstance)
                .map(Held.class::cast)
                .toList();
        assertThat(held).hasSize(1);
        assertThat(results)
                .filteredOn(new AlreadyReserved(held.getFirst().reservationId())::equals)
                .hasSize(49);
        assertUnitsTaken(1);
    }

    @Test
    void theSameRequestManyTimesGetsTheSameAnswer() throws Exception {
        UUID buyer = UUID.randomUUID();
        Optional<String> token = tokenFor(buyer);
        List<ReservationResult> results = race(50, i -> () -> service.reserve(saleId, buyer, token, "key"));

        assertThat(results).hasSize(50).hasOnlyElementsOfType(Held.class).containsOnly(results.getFirst());
        assertUnitsTaken(1);
    }

    /** Prepares all calls first, so that when the latch opens they really start together. */
    private static List<ReservationResult> race(int calls, IntFunction<Supplier<ReservationResult>> prepare)
            throws Exception {
        CountDownLatch ready = new CountDownLatch(calls);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ReservationResult>> futures = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < calls; i++) {
                Supplier<ReservationResult> call = prepare.apply(i);
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return call.get();
                }));
            }
            ready.await();
            start.countDown();
        }
        List<ReservationResult> results = new ArrayList<>();
        for (Future<ReservationResult> future : futures) {
            results.add(future.get());
        }
        return results;
    }

    private Optional<String> tokenFor(UUID buyer) {
        return Optional.of(tokens.sign(new AdmissionToken(
                saleId, buyer, UUID.randomUUID(), Instant.now().plusSeconds(60))));
    }

    /** Every unit is either in stock or in exactly one hold (invariant I3). */
    private void assertUnitsTaken(int expected) {
        assertThat(redis.opsForValue().get(keyPrefix + "stock")).isEqualTo("" + (STOCK - expected));
        assertThat(redis.keys(keyPrefix + "hold:*")).hasSize(expected);
        assertThat(redis.opsForZSet().size(keyPrefix + "expiry")).isEqualTo(expected);
    }
}
