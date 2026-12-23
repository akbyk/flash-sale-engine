package io.github.akbyk.flashsale.orders.config;

import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * @param inventoryUrl where the inventory service is, for example {@code http://inventory:8082}
 * @param inventoryTimeout how long to wait for inventory, first for a connection and then for the answer
 */
@Validated
@ConfigurationProperties("flashsale.orders")
public record OrdersProperties(
        @NotNull URI inventoryUrl,
        @DefaultValue("300ms") @DurationMin(millis = 1) Duration inventoryTimeout) {}
