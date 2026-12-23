package io.github.akbyk.flashsale.waitingroom.infrastructure.redis;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.util.List;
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
        assertThat(join("c")).containsExactly("JOINED", "1", "1");
        assertThat(join("a")).containsExactly("JOINED", "2", "2");
        assertThat(join("b")).containsExactly("JOINED", "3", "3");

        assertThat(status("c")).containsExactly("WAITING", "1", "3");
        assertThat(status("a")).containsExactly("WAITING", "2", "3");
        assertThat(status("d")).containsExactly("NOT_IN_QUEUE");
    }

    @Test
    void joiningAgainKeepsThePlace() {
        state("OPEN");
        join("a");
        join("b");

        assertThat(join("a")).containsExactly("JOINED", "1", "2");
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

    private void state(String state) {
        redis.opsForValue().set(sale + "state", state);
    }

    private List<String> join(String buyerId) {
        return run("join.lua", buyerId, "state", "seq", "queue");
    }

    private List<String> status(String buyerId) {
        return run("status.lua", buyerId, "state", "queue");
    }

    @SuppressWarnings("unchecked")
    private List<String> run(String script, String buyerId, String... keys) {
        List<String> fullKeys = Stream.of(keys).map(key -> sale + key).toList();
        return redis.execute(RedisScript.of(new ClassPathResource("lua/" + script), List.class), fullKeys, buyerId);
    }
}
