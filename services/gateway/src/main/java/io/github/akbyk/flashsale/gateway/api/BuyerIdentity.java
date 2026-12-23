package io.github.akbyk.flashsale.gateway.api;

import io.github.akbyk.flashsale.gateway.config.GatewayProperties;
import io.github.akbyk.flashsale.platform.security.BuyerCookies;
import io.github.akbyk.flashsale.platform.web.id.IdGenerator;
import io.github.akbyk.flashsale.platform.web.request.MdcKeys;
import io.github.akbyk.flashsale.platform.web.request.RequestHeaders;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.function.HandlerFilterFunction;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Finds out which buyer sends a request and tells the services. They trust {@code X-Buyer-Id} without a check, so the
 * only id they may ever see is the one from a cookie that we signed.
 */
@Component
class BuyerIdentity implements HandlerFilterFunction<ServerResponse, ServerResponse> {

    static final String COOKIE = "fs_buyer";

    /** The load test key and the simulator headers are only for the gateway itself. */
    private static final List<String> INTERNAL_PREFIXES =
            List.of("x-buyer-", "x-sim-", "x-load-test-", "x-forwarded-", "forwarded", "cookie");

    private final BuyerCookies cookies;
    private final IdGenerator ids;
    private final int maxAgeSeconds;

    BuyerIdentity(BuyerCookies cookies, IdGenerator ids, GatewayProperties properties) {
        this.cookies = cookies;
        this.ids = ids;
        this.maxAgeSeconds = Math.toIntExact(properties.buyerCookieMaxAge().toSeconds());
    }

    @Override
    public ServerResponse filter(ServerRequest request, HandlerFunction<ServerResponse> next) throws Exception {
        Optional<UUID> knownBuyer = knownBuyer(request);
        UUID buyerId = knownBuyer.orElseGet(ids::next);
        // Replaces an id that the client sent, so the log cannot be fooled either.
        MDC.put(MdcKeys.BUYER_ID, buyerId.toString());

        ServerResponse response = next.handle(ServerRequest.from(request)
                .headers(headers -> replaceInternalHeaders(headers, buyerId))
                .build());
        if (knownBuyer.isEmpty()) {
            response.cookies().add(COOKIE, newCookie(buyerId));
        }
        return response;
    }

    /** A browser can send several cookies with the same name. One that we signed is enough. */
    private Optional<UUID> knownBuyer(ServerRequest request) {
        return request.cookies().getOrDefault(COOKIE, List.of()).stream()
                .flatMap(cookie -> cookies.verify(cookie.getValue()).stream())
                .findFirst();
    }

    private static void replaceInternalHeaders(HttpHeaders headers, UUID buyerId) {
        List.copyOf(headers.headerNames()).stream()
                .filter(name -> INTERNAL_PREFIXES.stream().anyMatch(name.toLowerCase(Locale.ROOT)::startsWith))
                .forEach(headers::remove);
        headers.set(RequestHeaders.BUYER_ID, buyerId.toString());
        // Set by RequestContextFilter. With it, the log lines of all services belong together.
        headers.set(RequestHeaders.REQUEST_ID, MDC.get(MdcKeys.REQUEST_ID));
    }

    private Cookie newCookie(UUID buyerId) {
        Cookie cookie = new Cookie(COOKIE, cookies.sign(buyerId));
        cookie.setPath("/");
        cookie.setMaxAge(maxAgeSeconds);
        cookie.setHttpOnly(true); // Scripts in the page cannot read it.
        cookie.setSecure(true); // Never sent without encryption.
        cookie.setAttribute("SameSite", "Lax"); // Other sites cannot send POST requests as this buyer.
        return cookie;
    }
}
