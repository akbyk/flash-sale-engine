package io.github.akbyk.flashsale.gateway.api;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;

/** A small real HTTP server in place of a service. It remembers what it received. */
class StandInService {

    record Received(String request, String body, Headers headers) {

        List<String> header(String name) {
            return headers.getOrDefault(name, List.of());
        }
    }

    @FunctionalInterface
    interface Answer {
        void send(HttpExchange exchange) throws IOException;
    }

    /** The default of 50 is too short for a test with many visitors: Windows refuses the rest at once. */
    private static final int MAX_WAITING_CONNECTIONS = 1_000;

    final BlockingQueue<Received> received = new LinkedBlockingQueue<>();
    private HttpServer server;
    private volatile Answer answer;

    StandInService() {
        start(0);
        reset();
    }

    private void start(int port) {
        try {
            server = HttpServer.create(
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), port), MAX_WAITING_CONNECTIONS);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::handle);
        server.start();
    }

    /** Cuts all connections in the middle of what they were doing, then is back at the same address. */
    void crashAndRestart() {
        int port = server.getAddress().getPort();
        server.stop(0);
        start(port);
    }

    String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    void answers(Answer newAnswer) {
        answer = newAnswer;
    }

    void reset() {
        received.clear();
        // Sends the buyer id back, so a caller can see who the service thinks they are.
        answer = exchange -> {
            byte[] body = exchange.getRequestHeaders().getFirst("X-Buyer-Id").getBytes(UTF_8);
            exchange.getResponseHeaders()
                    .add("X-Request-Id", exchange.getRequestHeaders().getFirst("X-Request-Id"));
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        };
    }

    void stop() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            received.add(new Received(
                    exchange.getRequestMethod() + " " + exchange.getRequestURI(),
                    new String(exchange.getRequestBody().readAllBytes(), UTF_8),
                    exchange.getRequestHeaders()));
            answer.send(exchange);
        }
    }
}
