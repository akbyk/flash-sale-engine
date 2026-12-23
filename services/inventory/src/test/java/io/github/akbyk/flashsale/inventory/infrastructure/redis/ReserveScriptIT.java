package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/** Calls the script directly, with one test for each way through it. */
@SpringBootTest(webEnvironment = WebEnvironment.NONE)
@Import(RedisTestConfiguration.class)
class ReserveScriptIT {

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> RESERVE =
            RedisScript.of(new ClassPathResource("lua/reserve.lua"), List.class);

    private static final long NOW = 1_798_000_000_000L;
    private static final long HOLD_EXPIRES = NOW + 60_000;
    private static final long TOKEN_CUT_OFF = NOW + 30_000;

    private final StringRedisTemplate redis;
    private final String sale = "fs:inv:{" + UUID.randomUUID() + "}:";

    ReserveScriptIT(@Autowired StringRedisTemplate redis) {
        this.redis = redis;
    }

    @AfterEach
    void cleanUp() {
        redis.delete(redis.keys(sale + "*"));
    }

    @Test
    void givesAUnitAndRecordsIt() {
        load(5, 5, 0);

        assertThat(reserve("r1", "buyer", "key", "jti")).containsExactly("HELD", "r1", "" + HOLD_EXPIRES);

        assertThat(get("stock")).isEqualTo("4");
        assertThat(redis.opsForHash().entries(sale + "hold:r1"))
                .isEqualTo(Map.of(
                        "state", "HELD", "buyerId", "buyer", "createdAt", "" + NOW, "expiresAt", "" + HOLD_EXPIRES));
        assertThat(get("buyer:buyer")).isEqualTo("r1");
        assertThat(redis.opsForZSet().score(sale + "expiry", "r1")).isEqualTo(HOLD_EXPIRES);
        assertThat(get("jti:jti")).isEqualTo("1");
        assertThat(get("idem:buyer:key")).isEqualTo("r1|" + HOLD_EXPIRES);
    }

    @Test
    void onlyTheTokenAndTheStoredAnswerHaveATimeLimit() {
        load(5, 5, 0);
        reserve("r1", "buyer", "key", "jti");

        assertThat(redis.getExpire(sale + "jti:jti")).isBetween(100L, 120L);
        assertThat(redis.getExpire(sale + "idem:buyer:key")).isBetween(3500L, 3600L);
        for (String key : List.of("stock", "total", "hold:r1", "buyer:buyer", "expiry")) {
            assertThat(redis.getExpire(sale + key)).as(key).isEqualTo(-1);
        }
    }

    @Test
    void aRetryGetsTheFirstAnswerEvenAfterTheTokenExpired() {
        load(5, 5, 0);
        reserve("r1", "buyer", "key", "jti");

        assertThat(reserveAt(TOKEN_CUT_OFF + 1, "r2", "buyer", "key", "jti"))
                .containsExactly("IDEMPOTENT", "r1|" + HOLD_EXPIRES);

        assertThat(get("stock")).isEqualTo("4");
        assertNoHold("r2");
    }

    @Test
    void aBuyerWithAUnitIsToldWhichOneEvenWithABurnedToken() {
        load(5, 5, 0);
        reserve("r1", "buyer", "key", "jti");

        assertThat(reserve("r2", "buyer", "new-key", "jti")).containsExactly("ALREADY_RESERVED", "r1");
        assertThat(reserve("r3", "buyer", "new-key", "new-jti")).containsExactly("ALREADY_RESERVED", "r1");

        assertThat(get("stock")).isEqualTo("4");
        assertThat(get("jti:new-jti")).isNull();
    }

    @Test
    void refusesABurnedToken() {
        load(5, 5, 0);
        redis.opsForValue().set(sale + "jti:jti", "1");

        assertThat(reserve("r1", "buyer", "key", "jti")).containsExactly("NOT_ADMITTED");

        assertThat(get("stock")).isEqualTo("5");
        assertNoHold("r1");
    }

    @Test
    void acceptsATokenUntilItsCutOff() {
        load(5, 5, 0);

        assertThat(reserveAt(TOKEN_CUT_OFF + 1, "r1", "late", "key", "jti1")).containsExactly("NOT_ADMITTED");
        assertThat(reserveAt(TOKEN_CUT_OFF, "r2", "exact", "key", "jti2")).containsExactly("NOT_ADMITTED");
        assertThat(reserveAt(TOKEN_CUT_OFF - 1, "r3", "early", "key", "jti3")).startsWith("HELD", "r3");

        assertThat(get("stock")).isEqualTo("4");
    }

    @Test
    void whenAllUnitsAreHeldTheTokenStaysUsable() {
        load(0, 5, 4);

        assertThat(reserve("r1", "buyer", "key", "jti")).containsExactly("ALL_UNITS_HELD");
        assertNoHold("r1");
        assertThat(get("jti:jti")).isNull();

        redis.opsForValue().increment(sale + "stock"); // Someone gave their unit back.
        assertThat(reserve("r2", "buyer", "key", "jti")).startsWith("HELD", "r2");
    }

    @Test
    void isSoldOutOnlyWhenEveryUnitIsCommitted() {
        load(0, 5, 5);

        assertThat(reserve("r1", "buyer", "key", "jti")).containsExactly("SOLD_OUT");

        assertThat(get("stock")).isEqualTo("0");
        assertNoHold("r1");
    }

    @Test
    void aSaleThatWasNeverLoadedSellsNothing() {
        assertThat(reserve("r1", "buyer", "key", "jti")).containsExactly("SOLD_OUT");

        assertThat(redis.keys(sale + "*")).isEmpty();
    }

    @Test
    void twoHundredBuyersGetExactlyTenUnits() throws Exception {
        load(10, 10, 0);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<List<String>>> answers = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 200; i++) {
                String n = "" + i;
                answers.add(executor.submit(() -> {
                    start.await();
                    return reserve("r" + n, "buyer" + n, "key", "jti" + n);
                }));
            }
            start.countDown();
        }

        List<String> outcomes = new ArrayList<>();
        for (Future<List<String>> answer : answers) {
            outcomes.add(answer.get().getFirst());
        }
        assertThat(outcomes).filteredOn("HELD"::equals).hasSize(10);
        assertThat(outcomes).filteredOn("ALL_UNITS_HELD"::equals).hasSize(190);
        assertThat(get("stock")).isEqualTo("0");
        assertThat(redis.opsForZSet().size(sale + "expiry")).isEqualTo(10);
    }

    private void load(int stock, int total, int committed) {
        redis.opsForValue()
                .multiSet(Map.of(
                        sale + "stock", "" + stock, sale + "total", "" + total, sale + "committed", "" + committed));
    }

    private List<String> reserve(String reservationId, String buyer, String idempotencyKey, String jti) {
        return reserveAt(NOW, reservationId, buyer, idempotencyKey, jti);
    }

    @SuppressWarnings("unchecked")
    private List<String> reserveAt(long now, String reservationId, String buyer, String idempotencyKey, String jti) {
        List<String> keys = List.of(
                sale + "stock",
                sale + "buyer:" + buyer,
                sale + "hold:" + reservationId,
                sale + "expiry",
                sale + "idem:" + buyer + ":" + idempotencyKey,
                sale + "jti:" + jti,
                sale + "committed",
                sale + "total");
        return redis.execute(RESERVE, keys, reservationId, buyer, "" + now, "" + HOLD_EXPIRES, "" + TOKEN_CUT_OFF);
    }

    private String get(String key) {
        return redis.opsForValue().get(sale + key);
    }

    private void assertNoHold(String reservationId) {
        assertThat(redis.hasKey(sale + "hold:" + reservationId)).isFalse();
        assertThat(redis.opsForZSet().score(sale + "expiry", reservationId)).isNull();
    }
}
