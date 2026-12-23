package io.github.akbyk.flashsale.waitingroom.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import io.github.akbyk.flashsale.platform.security.AdmissionTokens;
import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The whole way with the real schedule: join, wait, and get a token that inventory would accept. */
@SpringBootTest(
        properties = {
            "flashsale.waiting-room.admission-interval=50ms",
            "logging.level.io.github.akbyk.flashsale=DEBUG",
            "logging.level.org.springframework.web=DEBUG"
        })
@AutoConfigureMockMvc
@Import(RedisTestConfiguration.class)
@DirtiesContext // Stops the fast loop, which would otherwise keep running during other tests.
@ExtendWith(OutputCaptureExtension.class)
class AdmissionLoopIT {

    private static final String QUEUE = "/api/v1/sales/{saleId}/queue";

    private final MockMvcTester mvc;
    private final StringRedisTemplate redis;
    private final UUID saleId = UUID.randomUUID();
    private final UUID buyerId = UUID.randomUUID();

    AdmissionLoopIT(@Autowired MockMvcTester mvc, @Autowired StringRedisTemplate redis) {
        this.mvc = mvc;
        this.redis = redis;
    }

    @AfterEach
    void cleanUp() {
        redis.opsForSet().remove("fs:wr:sales", saleId.toString());
        redis.delete(redis.keys("fs:wr:{" + saleId + "}:*"));
    }

    @Test
    void theScheduledLoopGivesTheBuyerASignedToken(@Autowired AdmissionTokens tokens, CapturedOutput output)
            throws Exception {
        assertThat(mvc.post().uri("/internal/v1/sales/{saleId}/open", saleId)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(join()).hasStatus(HttpStatus.ACCEPTED);

        await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(status())
                        .bodyJson()
                        .extractingPath("$.status")
                        .isEqualTo("ADMITTED"));

        String body = status().getResponse().getContentAsString();
        String signed = JsonPath.read(body, "$.admissionToken");
        AdmissionToken token = tokens.verify(signed).orElseThrow();
        assertThat(token.saleId()).isEqualTo(saleId);
        assertThat(token.buyerId()).isEqualTo(buyerId);
        assertThat(token.expiresAt()).hasToString(JsonPath.read(body, "$.admissionExpiresAt"));

        // Joining again does not send an admitted buyer to the back.
        MvcTestResult again = join();
        assertThat(again).hasStatusOk();
        assertThat(again).bodyJson().isStrictlyEqualTo(body);

        // Only the start of the token: Spring shortens long values in its log, so the whole one would never match.
        assertThat(output)
                .contains("Admitted 1 buyers", "QueueStatusResponse[status=ADMITTED]")
                .doesNotContain(signed.substring(0, 10));
    }

    private MvcTestResult join() {
        return mvc.post().uri(QUEUE, saleId).header("X-Buyer-Id", buyerId).exchange();
    }

    private MvcTestResult status() {
        return mvc.get()
                .uri(QUEUE + "/me", saleId)
                .header("X-Buyer-Id", buyerId)
                .exchange();
    }

    /** Stands in for inventory, with ten free units. */
    @TestConfiguration(proxyBeanMethods = false)
    static class TenUnits {

        @Bean(destroyMethod = "") // HttpServer has no matching method; the JVM ends it with the tests.
        HttpServer inventory() throws IOException {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            byte[] answer = "{\"remaining\": 10, \"soldOut\": false, \"holders\": []}".getBytes();
            server.createContext("/", exchange -> {
                try (exchange) {
                    exchange.getRequestBody().readAllBytes();
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, answer.length);
                    exchange.getResponseBody().write(answer);
                }
            });
            server.start();
            return server;
        }

        @Bean
        DynamicPropertyRegistrar inventoryUrl(HttpServer inventory) {
            return registry -> registry.add(
                    "flashsale.waiting-room.inventory-url",
                    () -> "http://localhost:" + inventory.getAddress().getPort());
        }
    }
}
