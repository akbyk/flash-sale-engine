package io.github.akbyk.flashsale.orders;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.Function;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/** Stands in for the inventory service, over real HTTP. By default it agrees to everything. */
public final class FakeInventory implements AutoCloseable {

    /** What inventory answers. The bodies must stay equal to the ones of the real service. */
    public record Answer(int status, String body) {

        public static final Answer CHECKING_OUT = new Answer(200, "{\"expiresAt\": \"2030-01-01T00:00:00Z\"}");
        public static final Answer COMMITTED = new Answer(204, "");

        public static Answer problem(int status, String code) {
            return new Answer(status, "{\"status\": " + status + ", \"code\": \"" + code + "\"}");
        }
    }

    public record Call(String path, String buyerId, String requestId) {}

    private final HttpServer server;
    private final List<Call> calls = new CopyOnWriteArrayList<>();
    private volatile Function<Call, Answer> onCheckout;
    private volatile Function<Call, Answer> onCommit;

    FakeInventory() throws IOException {
        reset();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 1_000);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::handle);
        server.start();
    }

    public void reset() {
        calls.clear();
        onCheckout = call -> Answer.CHECKING_OUT;
        onCommit = call -> Answer.COMMITTED;
    }

    public void onCheckout(Function<Call, Answer> answer) {
        onCheckout = answer;
    }

    public void onCommit(Function<Call, Answer> answer) {
        onCommit = answer;
    }

    public List<Call> calls() {
        return List.copyOf(calls);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var headers = exchange.getRequestHeaders();
            Call call = new Call(
                    exchange.getRequestURI().getPath(),
                    headers.getFirst("X-Buyer-Id"),
                    headers.getFirst("X-Request-Id"));
            calls.add(call);
            Answer answer = (call.path().endsWith("/commit") ? onCommit : onCheckout).apply(call);
            byte[] body = answer.body().getBytes();
            exchange.getResponseHeaders()
                    .set("Content-Type", answer.status() < 300 ? "application/json" : "application/problem+json");
            exchange.sendResponseHeaders(answer.status(), body.length == 0 ? -1 : body.length);
            exchange.getResponseBody().write(body);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class Configuration {

        @Bean
        FakeInventory fakeInventory() throws IOException {
            return new FakeInventory();
        }

        @Bean
        DynamicPropertyRegistrar inventoryUrl(FakeInventory inventory) {
            return registry -> registry.add(
                    "flashsale.orders.inventory-url",
                    () -> "http://localhost:" + inventory.server.getAddress().getPort());
        }
    }
}
