package io.github.akbyk.flashsale.inventory.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.akbyk.flashsale.inventory.application.StockGate;
import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import io.github.akbyk.flashsale.platform.security.AdmissionTokens;
import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The worst case: the buyer is told 503, but Redis reserves the unit a moment later. */
@SpringBootTest(properties = "spring.data.redis.timeout=500ms")
@AutoConfigureMockMvc
@Import(RedisTestConfiguration.class)
class SlowRedisIT {

    private final UUID saleId = UUID.randomUUID();
    private final UUID buyerId = UUID.randomUUID();
    private final String keyPrefix = "fs:inv:{" + saleId + "}:";

    @Test
    void aRetryAfterATimeoutFindsTheUnitThatWasReservedAnyway(
            @Autowired MockMvcTester mvc,
            @Autowired StringRedisTemplate redis,
            @Autowired AdmissionTokens tokens,
            @Autowired StockGate stockGate) {
        stockGate.arm(saleId, 5);
        String token = tokens.sign(new AdmissionToken(
                saleId, buyerId, UUID.randomUUID(), Instant.now().plusSeconds(60)));
        redis.execute((RedisCallback<Object>)
                connection -> connection.execute("CLIENT", "PAUSE".getBytes(), "1500".getBytes(), "ALL".getBytes()));

        MvcTestResult first = reserve(mvc, token);

        assertThat(first).hasStatus(HttpStatus.SERVICE_UNAVAILABLE).hasHeader(HttpHeaders.RETRY_AFTER, "1");
        assertThat(first).bodyJson().extractingPath("$.code").isEqualTo("STOCK_UNAVAILABLE");

        await().atMost(Duration.ofSeconds(20))
                .ignoreExceptions()
                .untilAsserted(() ->
                        assertThat(redis.opsForValue().get(keyPrefix + "stock")).isEqualTo("4"));
        String reservationId = redis.opsForValue().get(keyPrefix + "buyer:" + buyerId);

        MvcTestResult retry = reserve(mvc, token);

        assertThat(retry).hasStatus(HttpStatus.CREATED);
        assertThat(retry).bodyJson().extractingPath("$.reservationId").isEqualTo(reservationId);
        assertThat(redis.opsForValue().get(keyPrefix + "stock")).isEqualTo("4");
        redis.delete(redis.keys(keyPrefix + "*"));
        redis.opsForSet().remove("fs:inv:sales", saleId.toString());
    }

    private MvcTestResult reserve(MockMvcTester mvc, String token) {
        return mvc.post()
                .uri("/api/v1/sales/{saleId}/reservations", saleId)
                .header("X-Buyer-Id", buyerId)
                .header("Admission-Token", token)
                .header("Idempotency-Key", "key")
                .exchange();
    }
}
