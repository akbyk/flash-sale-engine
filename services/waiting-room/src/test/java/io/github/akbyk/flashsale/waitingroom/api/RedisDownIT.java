package io.github.akbyk.flashsale.waitingroom.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** Nothing listens on port 1, so every connection is refused. */
@SpringBootTest(properties = {"spring.data.redis.host=localhost", "spring.data.redis.port=1"})
@AutoConfigureMockMvc
class RedisDownIT {

    private static final String QUEUE = "/api/v1/sales/{saleId}/queue";

    private final MockMvcTester mvc;
    private final UUID saleId = UUID.randomUUID();
    private final UUID buyerId = UUID.randomUUID();

    RedisDownIT(@Autowired MockMvcTester mvc) {
        this.mvc = mvc;
    }

    @Test
    void everyRequestSaysThatTheQueueIsUnavailable() {
        assertUnavailable(
                mvc.post().uri(QUEUE, saleId).header("X-Buyer-Id", buyerId).exchange());
        assertUnavailable(mvc.get()
                .uri(QUEUE + "/me", saleId)
                .header("X-Buyer-Id", buyerId)
                .exchange());
        assertUnavailable(mvc.delete()
                .uri(QUEUE + "/me", saleId)
                .header("X-Buyer-Id", buyerId)
                .exchange());
        assertUnavailable(
                mvc.post().uri("/internal/v1/sales/{saleId}/open", saleId).exchange());
    }

    /** Not ready means no traffic. Still alive means no pointless restart. */
    @Test
    void isAliveButNotReady() {
        assertThat(mvc.get().uri("/actuator/health/readiness")).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(mvc.get().uri("/actuator/health/liveness")).hasStatusOk();
    }

    private static void assertUnavailable(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(result).hasHeader(HttpHeaders.RETRY_AFTER, "1");
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("QUEUE_UNAVAILABLE");
    }
}
