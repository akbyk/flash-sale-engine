package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import io.github.akbyk.flashsale.inventory.application.StockUnavailableException;
import io.github.akbyk.flashsale.inventory.config.InventoryProperties;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;

/** With room for one call at a time. */
class RedisScriptsTest {

    private static final Duration WAIT = Duration.ofMillis(50);

    private final RedisScripts scripts = new RedisScripts(
            mock(StringRedisTemplate.class),
            new InventoryProperties(
                    "fake-test-admission-token-key-do-not-use",
                    Duration.ofSeconds(60),
                    Duration.ofMinutes(5),
                    Duration.ofMillis(500),
                    1,
                    WAIT));

    @Test
    void aCallThatGetsNoTurnIsRefusedWithoutReachingRedis() throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        AtomicBoolean sent = new AtomicBoolean();
        Thread first = Thread.startVirtualThread(() -> scripts.call(redis -> {
            running.countDown();
            try {
                return finish.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }));
        running.await();

        assertThatThrownBy(() -> scripts.call(redis -> {
                    sent.set(true);
                    return "done";
                }))
                .isInstanceOf(StockUnavailableException.class)
                .hasCauseInstanceOf(TimeoutException.class);
        assertThat(sent).isFalse();

        finish.countDown();
        first.join();
        assertThat(scripts.<String>call(redis -> "done")).isEqualTo("done");
    }

    @Test
    void aFailedCallGivesItsTurnBack() {
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> scripts.call(redis -> {
                        throw new QueryTimeoutException("no answer");
                    }))
                    .hasCauseInstanceOf(QueryTimeoutException.class);
        }
    }
}
