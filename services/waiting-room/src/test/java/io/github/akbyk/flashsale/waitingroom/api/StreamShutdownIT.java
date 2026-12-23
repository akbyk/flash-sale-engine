package io.github.akbyk.flashsale.waitingroom.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import io.github.akbyk.flashsale.waitingroom.WaitingRoomApplication;
import io.github.akbyk.flashsale.waitingroom.application.WaitingLine;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Version;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;

/**
 * The server waits up to 30 s for running requests before it stops. A stream runs for minutes. This test stops an
 * application of its own, because the one that Spring manages for tests must stay usable.
 */
@SpringBootTest
@AutoConfigureMockMvc // Not used here, but lets this test share its application with QueueIT.
@Import(RedisTestConfiguration.class)
class StreamShutdownIT {

    private final GenericContainer<?> redisContainer;
    private final WaitingLine line;
    private final StringRedisTemplate redis;
    private final UUID saleId = UUID.randomUUID();
    private final UUID buyerId = UUID.randomUUID();

    StreamShutdownIT(
            @Autowired GenericContainer<?> redisContainer,
            @Autowired WaitingLine line,
            @Autowired StringRedisTemplate redis) {
        this.redisContainer = redisContainer;
        this.line = line;
        this.redis = redis;
    }

    @AfterEach
    void cleanUp() {
        redis.opsForSet().remove("fs:wr:sales", saleId.toString());
        redis.delete(redis.keys("fs:wr:{" + saleId + "}:*"));
    }

    @Test
    void openStreamsDoNotHoldUpTheShutdown() throws Exception {
        line.open(saleId);
        line.join(saleId, buyerId, Instant.now());

        try (ConfigurableApplicationContext application = start();
                HttpClient http =
                        HttpClient.newBuilder().version(Version.HTTP_1_1).build();
                InputStream stream = http.send(
                                request(application.getEnvironment().getProperty("local.server.port")),
                                BodyHandlers.ofInputStream())
                        .body()) {
            assertThat(stream.read()).as("the stream is open").isNotEqualTo(-1);

            Instant start = Instant.now();
            application.close();

            assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(15));
            assertThat(new String(stream.readAllBytes()))
                    .as("ended properly, not cut off")
                    .endsWith("\n\n");
        }
    }

    private ConfigurableApplicationContext start() {
        return new SpringApplicationBuilder(WaitingRoomApplication.class)
                .run(
                        "--server.port=0",
                        "--spring.data.redis.host=" + redisContainer.getHost(),
                        "--spring.data.redis.port=" + redisContainer.getMappedPort(6379));
    }

    private HttpRequest request(String port) {
        return HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/v1/sales/" + saleId + "/queue/me/stream"))
                .header("X-Buyer-Id", buyerId.toString())
                .build();
    }
}
