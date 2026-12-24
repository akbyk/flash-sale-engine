package io.github.akbyk.flashsale.gateway.api;

import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.uri;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;

import io.github.akbyk.flashsale.gateway.config.GatewayProperties;
import org.springframework.cloud.gateway.server.mvc.handler.ProxyExchangeHandlerFunction;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Everything that can be reached from outside (docs/design.md §6.1). The paths are listed one by one, and ids must look
 * like ids. A pattern such as {@code /queue/**} would also match {@code /queue/../../internal}, and the gateway would
 * send that on unchanged.
 */
@Configuration(proxyBeanMethods = false)
class PublicRoutes {

    private static final String ID = "[0-9a-fA-F-]{36}";
    private static final String SALE = "/api/v1/sales/{saleId:" + ID + "}";

    private final BuyerIdentity buyerIdentity;
    private final ServiceFailures serviceFailures;

    PublicRoutes(BuyerIdentity buyerIdentity, ServiceFailures serviceFailures) {
        this.buyerIdentity = buyerIdentity;
        this.serviceFailures = serviceFailures;
    }

    // The first filter is the outermost one. So a new buyer gets their cookie even when the service fails, which
    // matters: the service may have put them in line before it became too slow to answer.

    @Bean
    RouterFunction<ServerResponse> waitingRoomRoutes(
            ProxyExchangeHandlerFunction forward,
            ProxyExchangeHandlerFunction forwardStream,
            GatewayProperties properties) {
        return route("waiting-room")
                .POST(SALE + "/queue", forward)
                .GET(SALE + "/queue/me", forward)
                .DELETE(SALE + "/queue/me", forward)
                .GET(SALE + "/queue/me/stream", forwardStream)
                .before(uri(properties.waitingRoomUrl()))
                .filter(buyerIdentity)
                .filter(serviceFailures)
                .build();
    }

    @Bean
    RouterFunction<ServerResponse> inventoryRoutes(ProxyExchangeHandlerFunction forward, GatewayProperties properties) {
        return route("inventory")
                .POST(SALE + "/reservations", forward)
                .DELETE(SALE + "/reservations/{reservationId:" + ID + "}", forward)
                .GET(SALE + "/stock", forward)
                .before(uri(properties.inventoryUrl()))
                .filter(buyerIdentity)
                .filter(serviceFailures)
                .build();
    }

    @Bean
    RouterFunction<ServerResponse> ordersRoutes(ProxyExchangeHandlerFunction forward, GatewayProperties properties) {
        return route("orders")
                .POST("/api/v1/orders", forward)
                .GET("/api/v1/orders/{orderId:" + ID + "}", forward)
                .before(uri(properties.ordersUrl()))
                .filter(buyerIdentity)
                .filter(serviceFailures)
                .build();
    }
}
