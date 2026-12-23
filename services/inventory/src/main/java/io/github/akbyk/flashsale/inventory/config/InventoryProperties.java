package io.github.akbyk.flashsale.inventory.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * @param admissionTokenKey signs admission tokens; at least 32 bytes, the same as in waiting-room. It has no
 *     default on purpose: a forgotten key must stop the start, not fall back to a known one.
 * @param holdDuration how long a buyer keeps a unit without checking out
 * @param checkoutDuration how long the unit stays reserved for the payment, counted from the checkout
 * @param sweepInterval pause between two searches for expired holds
 * @param maxRedisCalls how many calls to Redis may run at the same time. Without a limit, a sudden crowd shares the
 *     processor among so many calls that they all time out together.
 * @param redisCallWait how long a call waits for its turn before the buyer is told to try again
 */
@Validated
@ConfigurationProperties("flashsale.inventory")
public record InventoryProperties(
        @NotBlank String admissionTokenKey,
        @DefaultValue("60s") @DurationMin(seconds = 1) Duration holdDuration,
        @DefaultValue("5m") @DurationMin(seconds = 1) Duration checkoutDuration,
        @DefaultValue("500ms") @DurationMin(millis = 10) Duration sweepInterval,
        @DefaultValue("32") @Positive int maxRedisCalls,
        @DefaultValue("1s") @DurationMin(millis = 1) Duration redisCallWait) {

    /** The generated version would print the key. */
    @Override
    public String toString() {
        return "InventoryProperties[holdDuration=" + holdDuration + ", checkoutDuration=" + checkoutDuration
                + ", sweepInterval=" + sweepInterval + ", maxRedisCalls=" + maxRedisCalls + ", redisCallWait="
                + redisCallWait + "]";
    }
}
