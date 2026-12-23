package io.github.akbyk.flashsale.waitingroom.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import io.github.akbyk.flashsale.platform.web.id.IdGenerator;
import io.github.akbyk.flashsale.waitingroom.config.WaitingRoomProperties;
import io.github.akbyk.flashsale.waitingroom.domain.QueueStatus;
import io.github.akbyk.flashsale.waitingroom.domain.StockCheck;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

/** Real Redis, a stock that the test controls, and a clock that only moves when the test says so. */
@SpringBootTest
@AutoConfigureMockMvc // Not used here, but lets this test share its application with QueueIT.
@Import(RedisTestConfiguration.class)
class AdmitBuyersIT {

    private final WaitingLine line;
    private final Admissions admissions;
    private final AdmissionLease lease;
    private final IdGenerator ids;
    private final WaitingRoomProperties properties;
    private final StringRedisTemplate redis;

    private final UUID saleId = UUID.randomUUID();
    private final String keyPrefix = "fs:wr:{" + saleId + "}:";
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-23T12:00:00Z"));
    private final Set<UUID> holders = ConcurrentHashMap.newKeySet();
    private volatile int remaining = 1_000;
    private volatile boolean soldOut;
    private volatile boolean inventoryDown;

    AdmitBuyersIT(
            @Autowired WaitingLine line,
            @Autowired Admissions admissions,
            @Autowired AdmissionLease lease,
            @Autowired IdGenerator ids,
            @Autowired WaitingRoomProperties defaults,
            @Autowired StringRedisTemplate redis) {
        this.line = line;
        this.admissions = admissions;
        this.lease = lease;
        this.ids = ids;
        this.redis = redis;
        // The real pace: 150 buyers per second, so 15 in 100 ms and at most 30 in one round.
        this.properties = new WaitingRoomProperties(
                defaults.admissionTokenKey(),
                150,
                1.5,
                Duration.ofMillis(100),
                Duration.ofSeconds(60),
                defaults.inventoryUrl(),
                defaults.inventoryTimeout(),
                defaults.streamInterval(),
                defaults.streamHeartbeat(),
                defaults.streamDuration(),
                defaults.maxRedisCalls(),
                defaults.redisCallWait());
    }

    @BeforeEach
    void open() {
        line.open(saleId);
    }

    @AfterEach
    void cleanUp() {
        admissions.forget(saleId);
        redis.delete(redis.keys(keyPrefix + "*"));
    }

    @Test
    void letsInTheFrontAtThePlannedPace() {
        List<UUID> buyers = join(200);

        round();
        assertAdmitted(buyers, 30);
        for (int i = 1; i <= 10; i++) {
            pass(Duration.ofMillis(100));
            round();
            assertAdmitted(buyers, 30 + 15 * i);
        }
    }

    @Test
    void theAdmissionIsTheSameOnEveryPollAndExpiresAfterAMinute() {
        UUID buyerId = join(1).getFirst();
        round();

        QueueStatus.Admitted admitted = (QueueStatus.Admitted) status(buyerId);
        assertThat(admitted.admission().saleId()).isEqualTo(saleId);
        assertThat(admitted.admission().buyerId()).isEqualTo(buyerId);
        assertThat(admitted.admission().expiresAt()).isEqualTo(now.get().plusSeconds(60));
        assertThat(status(buyerId)).isEqualTo(admitted);

        pass(Duration.ofSeconds(60));
        assertThat(status(buyerId)).isInstanceOf(QueueStatus.AdmissionExpired.class);
    }

    @Test
    void pausesWhileAllUnitsAreHeldAndGoesOnWhenOneComesBack() {
        List<UUID> buyers = join(10);
        remaining = 0;
        rounds(5);
        assertAdmitted(buyers, 0);
        assertThat(((QueueStatus.Waiting) status(buyers.getFirst())).place().allUnitsHeld())
                .isTrue();

        remaining = 1;
        rounds(5);
        assertAdmitted(buyers, 2);

        // The first one takes the unit, the second one is too late.
        remaining = 0;
        holders.add(buyers.getFirst());
        rounds(5);
        assertAdmitted(buyers, 2);

        // Another unit comes back. One buyer with an admission is still trying, so only one more may come in.
        remaining = 1;
        rounds(5);
        assertAdmitted(buyers, 3);
    }

    @Test
    void soldOutIsFinal() {
        List<UUID> buyers = join(5);
        remaining = 0;
        soldOut = true;
        round();

        assertThat(status(buyers.getFirst())).isInstanceOf(QueueStatus.SoldOut.class);
        assertThat(admissions.openSales()).doesNotContain(saleId);

        soldOut = false;
        remaining = 5;
        admissions(lease).admitBuyers();
        assertThat(status(buyers.getFirst())).isInstanceOf(QueueStatus.SoldOut.class);
    }

    @Test
    void aClosedSaleIsForgotten() {
        List<UUID> buyers = join(5);
        line.close(saleId);
        round();

        assertThat(admissions.openSales()).doesNotContain(saleId);
        assertThat(redis.opsForZSet().zCard(keyPrefix + "queue")).isEqualTo(buyers.size());
    }

    /** Opening lists the sale first. The loop can look at it in between. */
    @Test
    void aSaleThatIsStillOpeningStaysListed() {
        redis.delete(keyPrefix + "state");
        round();

        assertThat(admissions.openSales()).contains(saleId);
    }

    @Test
    void withoutInventoryNobodyIsLetInAndNobodyLosesTheirPlace() {
        List<UUID> buyers = join(50);
        inventoryDown = true;
        rounds(5);
        assertAdmitted(buyers, 0);
        assertThat(((QueueStatus.Waiting) status(buyers.getLast())).place().position())
                .isEqualTo(50);

        inventoryDown = false;
        round();
        assertAdmitted(buyers, 30);
    }

    @Test
    void onlyTheLeaderDoesARound() {
        List<UUID> buyers = join(5);

        admissions((sale, duration) -> false).admitBuyers();
        assertAdmitted(buyers, 0);
    }

    /**
     * Four loops that all believe they are the leader. Everyone is let in exactly once, in order, and never more than
     * the free units allow.
     */
    @Test
    void severalLoopsAtOnceLetNobodyInTwice() throws Exception {
        List<UUID> buyers = join(400);
        remaining = 100; // 150 places
        int rounds = 100;

        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> loops = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 4; i++) {
                AdmitBuyersService loop = admissions((sale, duration) -> sale.equals(saleId));
                loops.add(executor.submit(() -> {
                    start.await();
                    for (int round = 0; round < rounds; round++) {
                        pass(Duration.ofMillis(10));
                        loop.admitBuyers();
                    }
                    return null;
                }));
            }
            start.countDown();
        }
        for (Future<?> loop : loops) {
            loop.get();
        }

        assertAdmitted(buyers, 150);
        Set<UUID> tokenIds = buyers.subList(0, 150).stream()
                .map(buyerId ->
                        ((QueueStatus.Admitted) status(buyerId)).admission().jti())
                .collect(Collectors.toSet());
        assertThat(tokenIds).hasSize(150);
    }

    @Test
    void leavingFreesTheTurnForSomeoneElse() {
        List<UUID> buyers = join(3);
        remaining = 1; // 2 places
        rounds(2);
        assertAdmitted(buyers, 2);

        line.leave(saleId, buyers.getFirst());
        rounds(2);

        assertThat(status(buyers.getFirst())).isInstanceOf(QueueStatus.NotInQueue.class);
        assertThat(status(buyers.get(2))).isInstanceOf(QueueStatus.Admitted.class);
    }

    private void rounds(int count) {
        for (int i = 0; i < count; i++) {
            pass(Duration.ofMillis(100));
            round();
        }
    }

    private void round() {
        // Without the real lease: its second is real time, but this test's clock is not.
        admissions((sale, duration) -> sale.equals(saleId)).admitBuyers();
    }

    private AdmitBuyersService admissions(AdmissionLease lease) {
        InstantSource time = now::get;
        return new AdmitBuyersService(
                admissions, lease, this::checkStock, ids, time.withZone(ZoneOffset.UTC), properties);
    }

    private StockCheck checkStock(UUID sale, List<UUID> buyerIds) {
        if (inventoryDown) {
            throw new InventoryUnavailableException(new IllegalStateException("down"));
        }
        return new StockCheck(
                remaining, soldOut, buyerIds.stream().filter(holders::contains).collect(Collectors.toSet()));
    }

    private void pass(Duration time) {
        now.updateAndGet(before -> before.plus(time));
    }

    private List<UUID> join(int count) {
        List<UUID> buyers = Stream.generate(UUID::randomUUID).limit(count).toList();
        buyers.forEach(buyerId -> line.join(saleId, buyerId, now.get()));
        return buyers;
    }

    private QueueStatus status(UUID buyerId) {
        return line.status(saleId, buyerId, now.get());
    }

    /** Exactly the first {@code count} buyers are in, everyone else is still in line. */
    private void assertAdmitted(List<UUID> buyers, int count) {
        assertThat(buyers.stream().map(this::status).map(Object::getClass).map(Class::getSimpleName))
                .containsExactlyElementsOf(Stream.concat(
                                Stream.generate(() -> "Admitted").limit(count),
                                Stream.generate(() -> "Waiting").limit(buyers.size() - count))
                        .toList());
    }
}
