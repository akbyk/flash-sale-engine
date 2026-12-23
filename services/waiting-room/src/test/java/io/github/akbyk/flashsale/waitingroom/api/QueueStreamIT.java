package io.github.akbyk.flashsale.waitingroom.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import io.github.akbyk.flashsale.platform.security.AdmissionTokens;
import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import io.github.akbyk.flashsale.waitingroom.application.WaitingLine;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Version;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

/** Over a real connection, because MockMvc has none that could stay open or break. */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {
            "flashsale.waiting-room.stream-interval=20ms",
            "flashsale.waiting-room.stream-heartbeat=500ms",
            "logging.level.io.github.akbyk.flashsale=DEBUG"
        })
@Import(RedisTestConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
@Timeout(60) // A stream that never says what the test waits for would block it forever.
class QueueStreamIT {

    private final WaitingLine line;
    private final StringRedisTemplate redis;
    private final int port;
    private final HttpClient http =
            HttpClient.newBuilder().version(Version.HTTP_1_1).build();
    private final UUID saleId = UUID.randomUUID();
    private final UUID first = UUID.randomUUID();
    private final UUID buyerId = UUID.randomUUID();
    private final String keyPrefix = "fs:wr:{" + saleId + "}:";

    QueueStreamIT(@Autowired WaitingLine line, @Autowired StringRedisTemplate redis, @LocalServerPort int port) {
        this.line = line;
        this.redis = redis;
        this.port = port;
    }

    @BeforeEach
    void twoBuyersInLine() {
        line.open(saleId);
        line.join(saleId, first, Instant.now());
        line.join(saleId, buyerId, Instant.now());
    }

    @AfterEach
    void cleanUp() {
        http.close();
        redis.opsForSet().remove("fs:wr:sales", saleId.toString());
        redis.delete(redis.keys(keyPrefix + "*"));
    }

    @Test
    void sendsEveryChangeUntilTheAdmissionExpires(@Autowired AdmissionTokens tokens, CapturedOutput output)
            throws Exception {
        try (Stream stream = open()) {
            assertThat(stream.next()).isEqualTo(new Event("position", waiting(false, 2)));

            line.leave(saleId, first);
            assertThat(stream.next()).isEqualTo(new Event("position", waiting(false, 1)));

            redis.opsForHash().put(keyPrefix + "loop", "allUnitsHeld", "1");
            assertThat(stream.next()).isEqualTo(new Event("all-held", waiting(true, 1)));

            UUID tokenId = UUID.randomUUID();
            admit(tokenId);
            Event admitted = stream.next();
            assertThat(admitted.name()).isEqualTo("admitted");
            String signed = JsonPath.read(admitted.data(), "$.admissionToken");
            assertThat(tokens.verify(signed).orElseThrow().jti()).isEqualTo(tokenId);

            redis.opsForHash().put(keyPrefix + "admitted:" + buyerId, "expiresAt", "1000");
            assertThat(stream.next()).isEqualTo(new Event("admission-expired", "{\"status\":\"ADMISSION_EXPIRED\"}"));
            assertThat(stream.next()).as("the stream has ended").isNull();
            assertThat(output).doesNotContain(signed.substring(0, 10));
        }
    }

    @Test
    void saysWhenTheSaleIsOver() throws Exception {
        try (Stream stream = open()) {
            stream.next();
            redis.opsForValue().set(keyPrefix + "state", "SOLD_OUT");
            assertThat(stream.next()).isEqualTo(new Event("sold-out", "{\"status\":\"SOLD_OUT\"}"));
            assertThat(stream.next()).isNull();
        }
        try (Stream stream = open()) {
            assertThat(stream.next().name()).as("also right after connecting").isEqualTo("sold-out");
            assertThat(stream.next()).isNull();
        }
        line.close(saleId);
        try (Stream stream = open()) {
            assertThat(stream.next()).isEqualTo(new Event("sale-ended", "{\"status\":\"SALE_ENDED\"}"));
            assertThat(stream.next()).isNull();
        }
    }

    @Test
    void saysWhenTheBuyerIsNotInLine() throws Exception {
        line.leave(saleId, buyerId);

        try (Stream stream = open()) {
            assertThat(stream.next()).isEqualTo(new Event("not-in-queue", "{\"status\":\"NOT_IN_QUEUE\"}"));
            assertThat(stream.next()).isNull();
        }
    }

    /** Nothing changes, so only the heartbeat is sent, and the same position is not repeated. */
    @Test
    void aQuietStreamSendsHeartbeats() throws Exception {
        try (Stream stream = open()) {
            assertThat(stream.next().name()).isEqualTo("position");
            assertThat(stream.next()).isEqualTo(new Event("heartbeat", "{}"));
            assertThat(stream.next()).isEqualTo(new Event("heartbeat", "{}"));
        }
    }

    @Test
    void anUnknownSaleIsANormalError() throws Exception {
        HttpResponse<String> response = http.send(request(UUID.randomUUID()), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).contains("application/problem+json");
        assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo("SALE_NOT_FOUND");
    }

    @Test
    void mayNotBeStoredByCaches() throws Exception {
        try (Stream stream = open()) {
            assertThat(stream.response().statusCode()).isEqualTo(200);
            assertThat(stream.response().headers().firstValue("Content-Type")).contains("text/event-stream");
            assertThat(stream.response().headers().firstValue("Cache-Control")).contains("no-store");
        }
    }

    /** Closing a tab is normal. It must stop the work for this buyer, and not look like a failure in the log. */
    @Test
    void aClosedTabEndsTheStreamQuietly(CapturedOutput output) throws Exception {
        try (Stream stream = open()) {
            stream.next();
        }

        await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(output).contains("A stream of sale " + saleId + " was closed"));
        // The server reports the broken connection on another thread, shortly after.
        await().during(Duration.ofMillis(500))
                .atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(output.toString()).doesNotContainPattern(" (WARN|ERROR) \\d+ --- "));
    }

    private void admit(UUID tokenId) {
        // The record first: a buyer who is in neither place would look like someone who has left.
        redis.opsForHash()
                .putAll(
                        keyPrefix + "admitted:" + buyerId,
                        Map.of(
                                "jti",
                                tokenId.toString(),
                                "expiresAt",
                                String.valueOf(Instant.now().plusSeconds(60).toEpochMilli())));
        redis.opsForZSet().remove(keyPrefix + "queue", buyerId.toString());
    }

    private HttpRequest request(UUID sale) {
        return HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/v1/sales/" + sale + "/queue/me/stream"))
                .header("X-Buyer-Id", buyerId.toString())
                .header("Accept", "text/event-stream")
                .build();
    }

    private Stream open() throws IOException, InterruptedException {
        HttpResponse<InputStream> response = http.send(request(saleId), BodyHandlers.ofInputStream());
        return new Stream(response, new BufferedReader(new InputStreamReader(response.body())));
    }

    private static String waiting(boolean allUnitsHeld, int position) {
        return "{\"status\":\"WAITING\",\"allUnitsHeld\":" + allUnitsHeld + ",\"position\":" + position
                + (allUnitsHeld ? "" : ",\"estimatedWaitSeconds\":1") + ",\"pollAfterSeconds\":1}";
    }

    private record Event(String name, String data) {}

    private record Stream(HttpResponse<InputStream> response, BufferedReader reader) implements AutoCloseable {

        /** The next event, or null if the server has ended the stream. */
        Event next() throws IOException {
            String name = null;
            String data = null;
            String text;
            while ((text = reader.readLine()) != null) {
                if (text.startsWith("event:")) {
                    name = text.substring("event:".length());
                } else if (text.startsWith("data:")) {
                    data = text.substring("data:".length()).strip(); // One space is allowed after the colon.
                } else if (text.isEmpty() && name != null) {
                    return new Event(name, data);
                }
            }
            return null;
        }

        @Override
        public void close() throws IOException {
            reader.close();
        }
    }
}
