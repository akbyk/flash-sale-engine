package io.github.akbyk.flashsale.inventory.config;

import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * @param admissionTokenKey signs admission tokens; at least 32 bytes, the same as in waiting-room. It has no
 *     default on purpose: a forgotten key must stop the start, not fall back to a known one.
 * @param holdDuration how long a buyer keeps a unit without checking out
 */
@Validated
@ConfigurationProperties("flashsale.inventory")
public record InventoryProperties(
        @NotBlank String admissionTokenKey,
        @DefaultValue("60s") @DurationMin(seconds = 1) Duration holdDuration) {

    /** The generated version would print the key. */
    @Override
    public String toString() {
        return "InventoryProperties[holdDuration=" + holdDuration + "]";
    }
}
