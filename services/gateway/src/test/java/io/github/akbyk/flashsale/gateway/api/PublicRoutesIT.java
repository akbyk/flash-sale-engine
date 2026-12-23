package io.github.akbyk.flashsale.gateway.api;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.sun.net.httpserver.HttpExchange;
import io.github.akbyk.flashsale.gateway.api.StandInService.Received;
import io.github.akbyk.flashsale.platform.security.BuyerCookies;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Version;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The whole gateway over real connections. Only the services behind it are replaced. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "flashsale.gateway.answer-timeout=3s")
@ExtendWith(OutputCaptureExtension.class)
class PublicRoutesIT {

    private static final String ID = "0193f3c4-7d1e-7a2b-9c3d-4e5f6a7b8c9d";
    private static final String SALE = "/api/v1/sales/" + ID;
    private static final Pattern PROBLEM_IN_LOG = Pattern.compile(" (WARN|ERROR) \\d+ --- ");
    private static final Map<String, StandInService> SERVICES = Map.of(
            "waiting-room", new StandInService(),
            "inventory", new StandInService(),
            "orders", new StandInService());

    private final HttpClient http =
            HttpClient.newBuilder().version(Version.HTTP_1_1).build();
    private final StandInService waitingRoom = SERVICES.get("waiting-room");
    private final BuyerCookies cookies;
    private final String gateway;

    PublicRoutesIT(@Autowired BuyerCookies cookies, @LocalServerPort int port) {
        this.cookies = cookies;
        this.gateway = "http://localhost:" + port;
    }

    @DynamicPropertySource
    static void addresses(DynamicPropertyRegistry registry) {
        SERVICES.forEach((name, service) -> registry.add("flashsale.gateway." + name + "-url", service::url));
    }

    @BeforeEach
    void reset() {
        SERVICES.values().forEach(StandInService::reset);
    }

    @AfterAll
    static void stop() {
        SERVICES.values().forEach(StandInService::stop);
    }

    @ParameterizedTest
    @CsvSource({
        "waiting-room, POST,   /api/v1/sales/" + ID + "/queue",
        "waiting-room, GET,    /api/v1/sales/" + ID + "/queue/me",
        "waiting-room, DELETE, /api/v1/sales/" + ID + "/queue/me",
        "waiting-room, GET,    /api/v1/sales/" + ID + "/queue/me/stream",
        "inventory,    POST,   /api/v1/sales/" + ID + "/reservations",
        "inventory,    DELETE, /api/v1/sales/" + ID + "/reservations/" + ID,
        "inventory,    GET,    /api/v1/sales/" + ID + "/stock",
        "orders,       POST,   /api/v1/orders",
        "orders,       GET,    /api/v1/orders/" + ID,
    })
    void sendsEachPathToItsService(String service, String method, String path) throws Exception {
        assertThat(send(request(path).method(method, BodyPublishers.noBody())).statusCode())
                .isEqualTo(200);

        SERVICES.forEach((name, standIn) -> assertThat(standIn.received)
                .as(name)
                .extracting(Received::request)
                .isEqualTo(name.equals(service) ? List.of(method + " " + path) : List.of()));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/internal/v1/sales/" + ID + "/arm",
                "/admin/v1/sales",
                "/api/v1/sales/" + ID,
                "/api/v1/sales/not-an-id/queue/me",
                SALE + "/queue/me/../../../../../../internal/v1/sales/" + ID + "/stock-check",
                SALE + "/queue/%2e%2e/%2e%2e/%2e%2e/%2e%2e/%2e%2e/internal/v1/sales",
                SALE + "/queue/..;/..;/internal",
                SALE + "/reservations/..",
                "/api/v1/sales/../queue/me",
                "/api/v1/orders/%2e%2e",
                "/api/v1/orders/..%2finternal",
                "//internal/v1/sales",
            })
    void nothingElseGetsThrough(String path) throws Exception {
        for (String method : List.of("GET", "POST", "DELETE")) {
            assertThat(send(request(path).method(method, BodyPublishers.noBody()))
                            .statusCode())
                    .isIn(400, 404);
        }
        assertThat(SERVICES.values())
                .allSatisfy(service -> assertThat(service.received).isEmpty());
    }

    @Test
    void passesOnTheRequestAndTheAnswer() throws Exception {
        SERVICES.get("orders").answers(exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/problem+json");
            exchange.getResponseHeaders().add("Retry-After", "7");
            exchange.sendResponseHeaders(409, 2);
            exchange.getResponseBody().write("{}".getBytes(UTF_8));
        });

        HttpResponse<String> response = send(request("/api/v1/orders?a=b%20c")
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", "key-1")
                .POST(BodyPublishers.ofString("{\"x\": 1}")));

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(response.body()).isEqualTo("{}");
        assertThat(response.headers().allValues("Content-Type")).containsExactly("application/problem+json");
        assertThat(response.headers().allValues("Retry-After")).containsExactly("7");
        Received received = SERVICES.get("orders").received.remove();
        assertThat(received.request()).isEqualTo("POST /api/v1/orders?a=b%20c");
        assertThat(received.body()).isEqualTo("{\"x\": 1}");
        assertThat(received.header("Idempotency-Key")).containsExactly("key-1");
    }

    @Test
    void aNewVisitorGetsACookieAndIsRecognisedNextTime() throws Exception {
        HttpResponse<String> first = send(request(SALE + "/queue/me"));

        String setCookie = first.headers().firstValue("Set-Cookie").orElseThrow();
        assertThat(setCookie)
                .startsWith("fs_buyer=" + first.body() + ".")
                .contains("; Max-Age=2592000", "; Path=/", "; Secure", "; HttpOnly", "; SameSite=Lax");
        assertThat(UUID.fromString(first.body()).version()).isEqualTo(7);

        HttpResponse<String> second =
                send(request(SALE + "/queue/me").header("Cookie", setCookie.substring(0, setCookie.indexOf(';'))));

        assertThat(second.body()).isEqualTo(first.body());
        assertThat(second.headers().allValues("Set-Cookie")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {ID, ID + ".", ID + ".AAAA", ".", "x", "\"\""})
    void aCookieThatWeDidNotSignIsReplaced(String forged) throws Exception {
        HttpResponse<String> response = send(request(SALE + "/queue/me").header("Cookie", "fs_buyer=" + forged));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isNotEqualTo(ID);
        assertThat(response.headers().firstValue("Set-Cookie").orElseThrow())
                .startsWith("fs_buyer=" + response.body() + ".");
    }

    @Test
    void aForgedCookieDoesNotHideTheRealOne() throws Exception {
        UUID buyerId = UUID.fromString(ID);

        HttpResponse<String> response = send(
                request(SALE + "/queue/me").header("Cookie", "fs_buyer=forged; fs_buyer=" + cookies.sign(buyerId)));

        assertThat(response.body()).isEqualTo(ID);
        assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
    }

    @Test
    void headersForInternalUseNeverComeFromOutside() throws Exception {
        UUID buyerId = UUID.randomUUID();
        send(request(SALE + "/queue/me")
                .header("Cookie", "fs_buyer=" + cookies.sign(buyerId))
                .header("X-Buyer-Id", ID)
                .header("x-buyer-id", ID)
                .header("X-Sim-Buyer", ID)
                .header("X-Sim-Key", "k")
                .header("X-Load-Test-Key", "k")
                .header("X-Forwarded-For", "1.2.3.4")
                .header("Forwarded", "for=1.2.3.4"));

        Received received = waitingRoom.received.remove();
        assertThat(received.header("X-Buyer-Id")).containsExactly(buyerId.toString());
        for (String name :
                List.of("X-Sim-Buyer", "X-Sim-Key", "X-Load-Test-Key", "X-Forwarded-For", "Forwarded", "Cookie")) {
            assertThat(received.header(name)).as(name).isEmpty();
        }
    }

    @Test
    void serviceAndClientSeeTheSameRequestId() throws Exception {
        HttpResponse<String> withoutId = send(request(SALE + "/queue/me"));
        assertThat(withoutId.headers().allValues("X-Request-Id"))
                .hasSize(1)
                .isEqualTo(waitingRoom.received.remove().header("X-Request-Id"));

        HttpResponse<String> withId = send(request(SALE + "/queue/me").header("X-Request-Id", ID));
        assertThat(withId.headers().allValues("X-Request-Id")).containsExactly(ID);
        assertThat(waitingRoom.received.remove().header("X-Request-Id")).containsExactly(ID);
    }

    /** Also checks that a late answer still gives the visitor their cookie: the service may have seen the request. */
    @Test
    void aServiceThatIsTooSlowGivesAGatewayTimeout(CapturedOutput output) throws Exception {
        var testIsOver = new CountDownLatch(1);
        waitingRoom.answers(exchange -> waitFor(testIsOver));

        HttpResponse<String> response = send(request(SALE + "/queue").POST(BodyPublishers.noBody()));
        testIsOver.countDown();

        assertThat(response.statusCode()).isEqualTo(504);
        assertThat(response.headers().firstValue("Content-Type")).contains("application/problem+json");
        assertThat(response.headers().firstValue("Retry-After")).contains("1");
        assertThat(response.headers().allValues("Set-Cookie")).hasSize(1);
        assertThat(response.body())
                .contains("\"code\":\"GATEWAY_TIMEOUT\"", "\"instance\":\"" + SALE + "/queue\"", "\"traceId\":\"");
        assertThat(waitingRoom.received).as("no second attempt").hasSize(1);
        assertThat(output).doesNotContain(" ERROR ");
    }

    @Test
    void aServiceThatHangsUpIsUnavailable() throws Exception {
        waitingRoom.answers(HttpExchange::close);

        HttpResponse<String> response = send(request(SALE + "/queue").POST(BodyPublishers.noBody()));

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body()).contains("\"code\":\"SERVICE_UNAVAILABLE\"");
        assertThat(waitingRoom.received).as("no second attempt").hasSize(1);
    }

    @Test
    void aStreamArrivesEventByEventAndOutlivesTheNormalTimeLimit(CapturedOutput output) throws Exception {
        var received = new CountDownLatch(1);
        waitingRoom.answers(exchange -> {
            startStream(exchange);
            sendEvent(exchange, "first");
            // Sent only after the first event has arrived, so nothing on the way may collect events.
            waitFor(received);
            Instant end = Instant.now().plus(Duration.ofSeconds(4));
            await().pollInterval(Duration.ofMillis(200))
                    .until(() -> Instant.now().isAfter(end));
            sendEvent(exchange, "last");
        });

        try (InputStream stream = openStream()) {
            assertThat(new String(stream.readNBytes("data:first\n\n".length()), UTF_8))
                    .isEqualTo("data:first\n\n");
            received.countDown();
            assertThat(new String(stream.readAllBytes(), UTF_8)).isEqualTo("data:last\n\n");
        }
        assertThat(output).doesNotContainPattern(PROBLEM_IN_LOG);
    }

    @Test
    void whenTheBrowserLeavesTheServiceNoticesAndTheLogStaysClean(CapturedOutput output) throws Exception {
        var serviceNoticed = new CompletableFuture<Exception>();
        waitingRoom.answers(exchange -> {
            startStream(exchange);
            try {
                await().pollInterval(Duration.ofMillis(50))
                        .atMost(Duration.ofSeconds(20))
                        .until(() -> {
                            sendEvent(exchange, "still there?");
                            return false;
                        });
            } catch (Exception e) { // Awaitility passes the IOException on, although it does not declare it.
                serviceNoticed.complete(e);
                throw e;
            }
        });

        InputStream stream = openStream();
        assertThat(stream.read()).isNotEqualTo(-1);
        stream.close();

        assertThat(serviceNoticed).succeedsWithin(Duration.ofSeconds(15));
        assertThat(output).doesNotContainPattern(PROBLEM_IN_LOG);
    }

    @Test
    void whenAServiceCrashesItsStreamsEndForTheBrowser(CapturedOutput output) throws Exception {
        var testIsOver = new CountDownLatch(1);
        waitingRoom.answers(exchange -> {
            startStream(exchange);
            sendEvent(exchange, "first");
            waitFor(testIsOver);
        });

        try (InputStream stream = openStream()) {
            assertThat(new String(stream.readNBytes("data:first\n\n".length()), UTF_8))
                    .isEqualTo("data:first\n\n");
            waitingRoom.crashAndRestart();
            assertThat(stream.read()).as("ended, not failed").isEqualTo(-1);
        } finally {
            testIsOver.countDown();
        }
        assertThat(output).contains("broke off a live stream").doesNotContain(" ERROR ");
    }

    @Test
    void manyVisitorsAtOnceNeverGetEachOthersIdentity() throws Exception {
        // Tomcat lets 100 new connections wait. Windows refuses the rest at once, and this test is not about that.
        int visitors = 90;
        var start = new CountDownLatch(1);
        List<CompletableFuture<HttpResponse<String>>> answers = new ArrayList<>();
        for (int i = 0; i < visitors; i++) {
            var answer = new CompletableFuture<HttpResponse<String>>();
            answers.add(answer);
            Thread.startVirtualThread(() -> {
                try {
                    start.await();
                    answer.complete(send(request(SALE + "/queue/me")));
                } catch (Exception e) {
                    answer.completeExceptionally(e);
                }
            });
        }
        start.countDown();

        List<String> buyerIds = new ArrayList<>();
        for (CompletableFuture<HttpResponse<String>> answer : answers) {
            HttpResponse<String> response = answer.get();
            assertThat(response.statusCode()).isEqualTo(200);
            // The body is the id that the service saw.
            assertThat(response.headers().firstValue("Set-Cookie").orElseThrow())
                    .startsWith("fs_buyer=" + response.body() + ".");
            buyerIds.add(response.body());
        }
        assertThat(buyerIds).hasSize(visitors).doesNotHaveDuplicates();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(gateway + path)).timeout(Duration.ofSeconds(30));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return http.send(request.build(), BodyHandlers.ofString());
    }

    private InputStream openStream() throws Exception {
        HttpResponse<InputStream> response =
                http.send(request(SALE + "/queue/me/stream").build(), BodyHandlers.ofInputStream());
        assertThat(response.headers().firstValue("Content-Type")).contains("text/event-stream");
        return response.body();
    }

    private static void startStream(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
    }

    private static void sendEvent(HttpExchange exchange, String data) throws IOException {
        exchange.getResponseBody().write(("data:" + data + "\n\n").getBytes(UTF_8));
        exchange.getResponseBody().flush();
    }

    private static void waitFor(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
