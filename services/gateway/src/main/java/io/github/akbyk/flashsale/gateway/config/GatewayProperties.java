package io.github.akbyk.flashsale.gateway.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * @param buyerCookieKey signs buyer cookies; at least 32 bytes, known only to the gateway. It has no default on
 *     purpose: a forgotten key must stop the start, not fall back to a known one.
 * @param buyerCookieMaxAge how long a browser remembers who it is
 * @param waitingRoomUrl where the waiting room is, for example {@code http://waiting-room:8081}
 * @param connectTimeout how long to wait for a connection to a service. In a sudden crowd, a connection attempt can get
 *     lost, and Linux repeats it only after 1 s.
 * @param answerTimeout how long a service may take for its answer. Longer than the services' own time limits, so
 *     that a buyer normally gets the more exact error of the service.
 * @param streamTimeout when a stream of live updates is cut. Longer than the 10 minutes after which the waiting room
 *     ends it properly.
 */
@Validated
@ConfigurationProperties("flashsale.gateway")
public record GatewayProperties(
        @NotBlank String buyerCookieKey,
        @DefaultValue("30d") @DurationMin(minutes = 1) Duration buyerCookieMaxAge,
        @NotNull URI waitingRoomUrl,
        @NotNull URI inventoryUrl,
        @NotNull URI ordersUrl,
        @DefaultValue("2s") @DurationMin(millis = 1) Duration connectTimeout,
        @DefaultValue("10s") @DurationMin(millis = 1) Duration answerTimeout,
        @DefaultValue("11m") @DurationMin(millis = 1) Duration streamTimeout) {

    /** The generated version would print the key. */
    @Override
    public String toString() {
        return "GatewayProperties[buyerCookieMaxAge=" + buyerCookieMaxAge + ", waitingRoomUrl=" + waitingRoomUrl
                + ", inventoryUrl=" + inventoryUrl + ", ordersUrl=" + ordersUrl + ", connectTimeout=" + connectTimeout
                + ", answerTimeout=" + answerTimeout + ", streamTimeout=" + streamTimeout + "]";
    }
}
