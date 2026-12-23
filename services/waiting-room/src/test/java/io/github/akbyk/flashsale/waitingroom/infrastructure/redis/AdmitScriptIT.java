package io.github.akbyk.flashsale.waitingroom.infrastructure.redis;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/** The planned pace here is 10 buyers per second, and a round lets in at most 2. */
@SpringBootTest
@AutoConfigureMockMvc // Not used here, but lets this test share its application with QueueIT.
@Import(RedisTestConfiguration.class)
class AdmitScriptIT {

    /** The start of a second, so the tests of the measured pace can count in full seconds. */
    private static final long NOW = 1_798_000_000_000L;

    private static final int RATE = 10;
    private static final int MANY = 1_000;

    private final StringRedisTemplate redis;
    private final String sale = "fs:wr:{" + UUID.randomUUID() + "}:";

    AdmitScriptIT(@Autowired StringRedisTemplate redis) {
        this.redis = redis;
    }

    @BeforeEach
    void open() {
        state("OPEN");
    }

    @AfterEach
    void cleanUp() {
        redis.delete(redis.keys(sale + "*"));
    }

    @Test
    void nothingHappensUnlessTheSaleIsOpen() {
        line("a");

        state("CLOSED");
        assertThat(admit(NOW, MANY)).containsExactly("SALE_ENDED");
        state("SOLD_OUT");
        assertThat(admit(NOW, MANY)).containsExactly("SALE_ENDED");
        redis.delete(sale + "state");
        assertThat(admit(NOW, MANY)).containsExactly("SALE_NOT_FOUND");

        assertThat(waiting()).containsExactly("a");
    }

    @Test
    void soldOutIsRememberedAndLetsNobodyIn() {
        line("a");

        assertThat(run(NOW, "1", "0", MANY)).containsExactly("SOLD_OUT");

        assertThat(redis.opsForValue().get(sale + "state")).isEqualTo("SOLD_OUT");
        assertThat(waiting()).containsExactly("a");
    }

    @Test
    void letsInTheFrontOfTheLine() {
        line("c", "a", "b");

        assertThat(admit(NOW, MANY)).containsExactly("ADMITTED", "2");

        assertThat(waiting()).containsExactly("b");
        assertThat(redis.opsForHash().entries(sale + "admitted:c"))
                .containsEntry("jti", "jti-1")
                .containsEntry("expiresAt", "" + (NOW + 60_000));
        assertThat(redis.opsForHash().get(sale + "admitted:a", "jti")).isEqualTo("jti-2");
        assertThat(redis.getExpire(sale + "admitted:c")).isBetween(500L, 600L);
        assertThat(unused()).containsExactly("a", "c");
    }

    @Test
    void anEmptyLineIsFine() {
        assertThat(admit(NOW, MANY)).containsExactly("ADMITTED", "0");
    }

    /** 10 buyers per second are one every 100 ms, no matter how often the loop runs. */
    @Test
    void keepsThePace() {
        line("a", "b", "c", "d", "e", "f", "g", "h");
        admit(NOW, MANY);

        assertThat(admit(NOW, MANY)).containsExactly("ADMITTED", "0");
        assertThat(admit(NOW + 50, MANY)).containsExactly("ADMITTED", "0");
        assertThat(admit(NOW + 100, MANY)).containsExactly("ADMITTED", "1");
        assertThat(admit(NOW + 250, MANY)).containsExactly("ADMITTED", "1");
        assertThat(admit(NOW + 300, MANY)).containsExactly("ADMITTED", "1");
    }

    @Test
    void aLongPauseDoesNotEndInARush() {
        line("a", "b", "c", "d", "e", "f");
        admit(NOW, MANY);

        assertThat(admit(NOW + 60_000, MANY)).containsExactly("ADMITTED", "2");
        assertThat(admit(NOW + 60_000, MANY)).as("nothing is left over").containsExactly("ADMITTED", "0");
    }

    /** Another instance's clock may be a little behind. */
    @Test
    void aClockThatIsBehindEarnsNothingTwice() {
        line("a", "b", "c", "d", "e", "f");
        admit(NOW, MANY);

        assertThat(admit(NOW - 1_000, MANY)).containsExactly("ADMITTED", "0");
        assertThat(admit(NOW, MANY)).containsExactly("ADMITTED", "0");
        assertThat(admit(NOW + 100, MANY)).containsExactly("ADMITTED", "1");
    }

    @Test
    void neverMoreUnusedAdmissionsThanPlaces() {
        line("a", "b", "c", "d", "e");

        assertThat(admit(NOW, 1)).containsExactly("ADMITTED", "1");
        assertThat(admit(NOW + 1_000, 1)).containsExactly("ADMITTED", "0");
        assertThat(admit(NOW + 2_000, 0)).containsExactly("ADMITTED", "0");
        assertThat(admit(NOW + 3_000, 2)).containsExactly("ADMITTED", "1");

        assertThat(waiting()).containsExactly("c", "d", "e");
    }

    @Test
    void aReservationMakesRoomForTheNextBuyer() {
        line("a", "b");
        admit(NOW, 1);

        assertThat(admit(NOW + 1_000, 1, "a")).containsExactly("ADMITTED", "1");

        assertThat(unused()).containsExactly("b");
    }

    @Test
    void anExpiredAdmissionMakesRoomForTheNextBuyer() {
        line("a", "b");
        admit(NOW, 1);

        assertThat(admit(NOW + 59_999, 1)).containsExactly("ADMITTED", "0");
        assertThat(admit(NOW + 60_000, 1)).containsExactly("ADMITTED", "1");

        assertThat(unused()).containsExactly("b");
    }

    @Test
    void remembersWhetherAllUnitsAreHeld() {
        run(NOW, "0", "1", 0);
        assertThat(loop("allUnitsHeld")).isEqualTo("1");

        run(NOW, "0", "0", 1);
        assertThat(loop("allUnitsHeld")).isEqualTo("0");
    }

    @Test
    void measuresThePaceOverTheLastFiveFullSeconds() {
        line(Stream.iterate(0, i -> i + 1).limit(100).map(i -> "b" + i).toArray(String[]::new));

        admit(NOW, MANY); // 2 buyers
        assertThat(loop("buyersPerSecond")).as("no full second yet").isNull();
        admit(NOW + 1_000, MANY); // 2 buyers
        assertThat(loop("buyersPerSecond")).isEqualTo("2");
        admit(NOW + 2_000, 0); // none
        admit(NOW + 3_000, 0);
        assertThat(loop("buyersPerSecond")).as("4 buyers in 3 seconds").isEqualTo("1");
        admit(NOW + 6_000, 0);
        assertThat(loop("buyersPerSecond")).as("the first second is too old").isEqualTo("0");
        assertThat(redis.getExpire(sale + "recent:" + NOW / 1000)).isBetween(1L, 10L);
    }

    @Test
    void aShortLineDoesNotLookLikeASlowOne() {
        for (int millis = 0; millis <= 1_000; millis += 100) {
            admit(NOW + millis, MANY);
        }

        assertThat(loop("buyersPerSecond")).as("never above the planned pace").isEqualTo("10");
    }

    @Test
    void onlyTheOwnerCanRenewTheLease() {
        assertThat(lease("a", 5_000)).isEqualTo(1);
        assertThat(lease("b", 60_000)).isZero();
        assertThat(lease("a", 60_000)).isEqualTo(1);
        assertThat(redis.getExpire(sale + "leader")).isGreaterThan(5);

        redis.delete(sale + "leader"); // What Redis does when the time is over.
        assertThat(lease("b", 60_000)).isEqualTo(1);
    }

    private List<String> admit(long now, int places, String... holders) {
        return run(now, "0", "0", places, holders);
    }

    @SuppressWarnings("unchecked")
    private List<String> run(long now, String soldOut, String allUnitsHeld, int places, String... holders) {
        List<String> keys = Stream.of("state", "queue", "unused", "loop", "admitted:", "recent:")
                .map(key -> sale + key)
                .toList();
        List<String> args = new ArrayList<>(List.of(
                "" + now,
                soldOut,
                allUnitsHeld,
                "" + places,
                "" + RATE,
                "2000",
                "" + (now + 60_000),
                "2",
                "jti-1",
                "jti-2"));
        args.addAll(List.of(holders));
        return redis.execute(RedisScript.of(new ClassPathResource("lua/admit.lua"), List.class), keys, args.toArray());
    }

    private Long lease(String owner, long millis) {
        return redis.execute(
                RedisScript.of(new ClassPathResource("lua/lease.lua"), Long.class),
                List.of(sale + "leader"),
                owner,
                "" + millis);
    }

    private void state(String state) {
        redis.opsForValue().set(sale + "state", state);
    }

    private void line(String... buyers) {
        for (int i = 0; i < buyers.length; i++) {
            redis.opsForZSet().add(sale + "queue", buyers[i], i + 1);
        }
    }

    private List<String> waiting() {
        return List.copyOf(redis.opsForZSet().range(sale + "queue", 0, -1));
    }

    private List<String> unused() {
        return List.copyOf(redis.opsForZSet().range(sale + "unused", 0, -1));
    }

    private Object loop(String field) {
        return redis.opsForHash().get(sale + "loop", field);
    }
}
