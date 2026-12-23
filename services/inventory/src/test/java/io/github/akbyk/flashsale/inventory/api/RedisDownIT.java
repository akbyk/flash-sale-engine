package io.github.akbyk.flashsale.inventory.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import io.github.akbyk.flashsale.platform.security.AdmissionTokens;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** Nothing listens on port 1, so every connection is refused. */
@SpringBootTest(properties = {"spring.data.redis.host=localhost", "spring.data.redis.port=1"})
@AutoConfigureMockMvc
class RedisDownIT {

    private final UUID saleId = UUID.randomUUID();
    private final MockMvcTester mvc;

    RedisDownIT(@Autowired MockMvcTester mvc) {
        this.mvc = mvc;
    }

    @Test
    void reservingFailsClosed(@Autowired AdmissionTokens tokens) {
        UUID buyerId = UUID.randomUUID();
        String token = tokens.sign(new AdmissionToken(
                saleId, buyerId, UUID.randomUUID(), Instant.now().plusSeconds(60)));

        assertUnavailable(mvc.post()
                .uri("/api/v1/sales/{saleId}/reservations", saleId)
                .header("X-Buyer-Id", buyerId)
                .header("Admission-Token", token)
                .header("Idempotency-Key", "key")
                .exchange());
    }

    @Test
    void armingFailsClosed() {
        assertUnavailable(mvc.post()
                .uri("/internal/v1/sales/{saleId}/arm", saleId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"total\": 100}")
                .exchange());
    }

    /** Not ready means no traffic. Still alive means no pointless restart. */
    @Test
    void isAliveButNotReady() {
        assertThat(mvc.get().uri("/actuator/health/readiness")).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(mvc.get().uri("/actuator/health/liveness")).hasStatusOk();
    }

    private static void assertUnavailable(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.SERVICE_UNAVAILABLE).hasHeader(HttpHeaders.RETRY_AFTER, "1");
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("STOCK_UNAVAILABLE");
    }
}
