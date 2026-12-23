package io.github.akbyk.flashsale.waitingroom.config;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.net.URI;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * @param admissionTokenKey signs admission tokens; at least 32 bytes, the same as in inventory. It has no default on
 *     purpose: a forgotten key must stop the start, not fall back to a known one.
 * @param admissionRate how many buyers per second should be let in
 * @param admissionFactor how many buyers may be let in for each free unit, because some never reserve
 * @param admissionInterval pause between two rounds of the admission loop
 * @param admissionDuration how long an admission is valid. Inventory remembers a used token for 120 s, so a token
 *     that lives longer could be used twice.
 * @param inventoryUrl where the inventory service is, for example {@code http://inventory:8082}
 * @param inventoryTimeout how long to wait for inventory, first for a connection and then for the answer
 * @param streamInterval how often a stream of live updates looks for news
 * @param streamHeartbeat how long a stream may be silent before it sends a sign of life
 * @param streamDuration when a stream ends, so a forgotten browser tab does not stay forever. A browser that is still
 *     there connects again by itself.
 * @param maxRedisCalls how many calls to Redis may run at the same time. Without a limit, a sudden crowd shares the
 *     processor among so many calls that they all time out together.
 * @param redisCallWait how long a call waits for its turn before the buyer is told to try again
 */
@Validated
@ConfigurationProperties("flashsale.waiting-room")
public record WaitingRoomProperties(
        @NotBlank String admissionTokenKey,
        @DefaultValue("150") @Positive int admissionRate,
        @DefaultValue("1.5") @DecimalMin("1") double admissionFactor,
        @DefaultValue("100ms") @DurationMin(millis = 10) Duration admissionInterval,

        @DefaultValue("60s") @DurationMin(seconds = 1) @DurationMax(seconds = 110)
        Duration admissionDuration,

        @NotNull URI inventoryUrl,
        @DefaultValue("200ms") @DurationMin(millis = 1) Duration inventoryTimeout,
        @DefaultValue("1s") @DurationMin(millis = 10) Duration streamInterval,
        @DefaultValue("15s") @DurationMin(millis = 10) Duration streamHeartbeat,
        @DefaultValue("10m") @DurationMin(millis = 10) Duration streamDuration,
        @DefaultValue("32") @Positive int maxRedisCalls,
        @DefaultValue("1s") @DurationMin(millis = 1) Duration redisCallWait) {

    /** Two rounds' worth, so one late round does not slow the line down. At least one, or a slow pace would never start. */
    public int maxBuyersPerRound() {
        return (int) Math.max(1, admissionRate * 2 * admissionInterval.toMillis() / 1000);
    }

    /** The generated version would print the key. */
    @Override
    public String toString() {
        return "WaitingRoomProperties[admissionRate=" + admissionRate + ", admissionFactor=" + admissionFactor
                + ", admissionInterval=" + admissionInterval + ", admissionDuration=" + admissionDuration
                + ", inventoryUrl=" + inventoryUrl + ", inventoryTimeout=" + inventoryTimeout
                + ", streamInterval=" + streamInterval + ", streamHeartbeat=" + streamHeartbeat + ", streamDuration="
                + streamDuration + ", maxRedisCalls=" + maxRedisCalls + ", redisCallWait=" + redisCallWait + "]";
    }
}
