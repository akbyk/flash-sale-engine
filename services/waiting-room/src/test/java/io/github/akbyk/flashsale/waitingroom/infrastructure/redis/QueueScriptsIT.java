package io.github.akbyk.flashsale.waitingroom.infrastructure.redis;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

@SpringBootTest
@AutoConfigureMockMvc // Not used here, but lets this test share its application with QueueIT.
@Import(RedisTestConfiguration.class)
class QueueScriptsIT {

    private static final long NOW = 1_798_000_000_000L;

    private final StringRedisTemplate redis;
    private final String sale = "fs:wr:{" + UUID.randomUUID() + "}:";

    QueueScriptsIT(@Autowired StringRedisTemplate redis) {
        this.redis = redis;
    }

    @AfterEach
    void cleanUp() {
        redis.delete(redis.keys(sale + "*"));
    }

    @Test
    void anUnknownSaleHasNoLine() {
        assertThat(join("a")).containsExactly("SALE_NOT_FOUND");
        assertThat(status("a")).containsExactly("SALE_NOT_FOUND");
        assertThat(redis.keys(sale + "*")).isEmpty();
    }

    @Test
    void buyersStandInTheOrderTheyJoined() {
        state("OPEN");

        // Not in alphabetical order, which Redis would use if two buyers had the same number.
        assertThat(join("c")).containsExactly("JOINED", "1", "1", "0", "");
        assertThat(join("a")).containsExactly("JOINED", "2", "2", "0", "");
        assertThat(join("b")).containsExactly("JOINED", "3", "3", "0", "");

        assertThat(status("c")).containsExactly("WAITING", "1", "3", "0", "");
        assertThat(status("a")).containsExactly("WAITING", "2", "3", "0", "");
        assertThat(status("d")).containsExactly("NOT_IN_QUEUE");
    }

    @Test
    void joiningAgainKeepsThePlace() {
        state("OPEN");
        join("a");
        join("b");

        assertThat(join("a")).containsExactly("JOINED", "1", "2", "0", "");
        assertThat(redis.opsForValue().get(sale + "seq")).isEqualTo("2");
    }

    @Test
    void aClosedSaleTakesNobody() {
        state("OPEN");
        join("a");
        state("CLOSED");

        assertThat(join("a")).containsExactly("SALE_NOT_LIVE");
        assertThat(join("b")).containsExactly("SALE_NOT_LIVE");
        assertThat(status("a")).containsExactly("SALE_ENDED");
        assertThat(redis.opsForZSet().zCard(sale + "queue")).isEqualTo(1);
    }

    @Test
    void aSoldOutSaleTakesNobody() {
        state("SOLD_OUT");

        assertThat(join("a")).containsExactly("SOLD_OUT");
        assertThat(status("a")).containsExactly("SOLD_OUT");
    }

    @Test
    void anAdmittedBuyerKeepsTheAdmissionUntilItExpires() {
        state("OPEN");
        admission("a", NOW + 1);

        assertThat(join("a")).containsExactly("ADMITTED", "jti-a", "" + (NOW + 1));
        assertThat(status("a")).containsExactly("ADMITTED", "jti-a", "" + (NOW + 1));
        assertThat(redis.opsForZSet().zCard(sale + "queue")).isZero();

        admission("a", NOW);
        assertThat(status("a")).containsExactly("ADMISSION_EXPIRED");
        assertThat(join("a")).containsExactly("JOINED", "1", "1", "0", "");
        assertThat(redis.hasKey(sale + "admitted:a")).isFalse();
    }

    @Test
    void waitingBuyersSeeWhatTheLoopKnows() {
        state("OPEN");
        redis.opsForHash().putAll(sale + "loop", Map.of("allUnitsHeld", "1", "buyersPerSecond", "42"));

        assertThat(join("a")).containsExactly("JOINED", "1", "1", "1", "42");
        assertThat(status("a")).containsExactly("WAITING", "1", "1", "1", "42");
    }

    @Test
    void leavingGivesUpThePlaceAndTheAdmission() {
        state("OPEN");
        join("a");
        join("b");
        admission("c", NOW + 1);
        redis.opsForZSet().add(sale + "unused", "c", NOW + 1);

        leave("a");
        leave("c");

        assertThat(redis.opsForZSet().range(sale + "queue", 0, -1)).containsExactly("b");
        assertThat(status("c")).containsExactly("NOT_IN_QUEUE");
        assertThat(redis.opsForZSet().zCard(sale + "unused")).isZero();
    }

    private void leave(String buyerId) {
        run("leave.lua", Long.class, buyerId, "queue", "unused", "admitted:" + buyerId);
    }

    private void admission(String buyerId, long expiresAt) {
        redis.opsForHash()
                .putAll(sale + "admitted:" + buyerId, Map.of("jti", "jti-" + buyerId, "expiresAt", "" + expiresAt));
    }

    private void state(String state) {
        redis.opsForValue().set(sale + "state", state);
    }

    @SuppressWarnings("unchecked")
    private List<String> join(String buyerId) {
        return run("join.lua", List.class, buyerId, "state", "seq", "queue", "admitted:" + buyerId, "loop");
    }

    @SuppressWarnings("unchecked")
    private List<String> status(String buyerId) {
        return run("status.lua", List.class, buyerId, "state", "queue", "admitted:" + buyerId, "loop");
    }

    private <T> T run(String script, Class<T> type, String buyerId, String... keys) {
        List<String> fullKeys = Stream.of(keys).map(key -> sale + key).toList();
        return redis.execute(RedisScript.of(new ClassPathResource("lua/" + script), type), fullKeys, buyerId, "" + NOW);
    }
}
