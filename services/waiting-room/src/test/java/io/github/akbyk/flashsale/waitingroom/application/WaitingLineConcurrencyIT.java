package io.github.akbyk.flashsale.waitingroom.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import io.github.akbyk.flashsale.waitingroom.domain.JoinResult;
import io.github.akbyk.flashsale.waitingroom.domain.JoinResult.Joined;
import io.github.akbyk.flashsale.waitingroom.domain.JoinResult.SaleNotLive;
import io.github.akbyk.flashsale.waitingroom.domain.QueuePlace;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

@SpringBootTest
@AutoConfigureMockMvc // Not used here, but lets this test share its application with QueueIT.
@Import(RedisTestConfiguration.class)
class WaitingLineConcurrencyIT {

    private final WaitingLine line;
    private final StringRedisTemplate redis;
    private final UUID saleId = UUID.randomUUID();
    private final String queueKey = "fs:wr:{" + saleId + "}:queue";

    WaitingLineConcurrencyIT(@Autowired WaitingLine line, @Autowired StringRedisTemplate redis) {
        this.line = line;
        this.redis = redis;
    }

    @BeforeEach
    void open() {
        line.open(saleId);
    }

    @AfterEach
    void cleanUp() {
        redis.opsForSet().remove("fs:wr:sales", saleId.toString());
        redis.delete(redis.keys("fs:wr:{" + saleId + "}:*"));
    }

    @Test
    void everyBuyerGetsTheirOwnPlace() throws Exception {
        List<JoinResult> results = joinTogether(2_000, UUID::randomUUID, () -> {});

        assertThat(results)
                .extracting(result -> ((Joined) result).place().position())
                .containsExactlyInAnyOrderElementsOf(
                        LongStream.rangeClosed(1, 2_000).boxed().toList());
    }

    @Test
    void oneBuyerGetsOnePlace() throws Exception {
        UUID buyerId = UUID.randomUUID();

        List<JoinResult> results = joinTogether(50, () -> buyerId, () -> {});

        assertThat(results).hasSize(50).containsOnly(new Joined(new QueuePlace(1, 1, false, Optional.empty())));
    }

    /** The line must stop growing at the moment the sale closes, even for requests that are already on their way. */
    @Test
    void nobodyJoinsAfterTheSaleHasClosed() throws Exception {
        List<Long> lengthAtClosing = new ArrayList<>();

        List<JoinResult> results = joinTogether(2_000, UUID::randomUUID, () -> {
            line.close(saleId);
            lengthAtClosing.add(redis.opsForZSet().zCard(queueKey));
        });

        long joined = results.stream().filter(Joined.class::isInstance).count();
        assertThat(redis.opsForZSet().zCard(queueKey)).isEqualTo(joined).isEqualTo(lengthAtClosing.getFirst());
        assertThat(results).filteredOn(SaleNotLive.class::isInstance).hasSize((int) (2_000 - joined));
    }

    private List<JoinResult> joinTogether(int requests, Supplier<UUID> buyer, Runnable atTheSameTime) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<JoinResult>> futures = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < requests; i++) {
                UUID buyerId = buyer.get();
                futures.add(executor.submit(() -> {
                    start.await();
                    return line.join(saleId, buyerId, Instant.now());
                }));
            }
            start.countDown();
            atTheSameTime.run();
        }
        List<JoinResult> results = new ArrayList<>();
        for (Future<JoinResult> future : futures) {
            results.add(future.get());
        }
        return results;
    }
}
