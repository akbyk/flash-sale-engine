package io.github.akbyk.flashsale.waitingroom.config;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** @param admissionRate how many buyers per second should be let in */
@Validated
@ConfigurationProperties("flashsale.waiting-room")
public record WaitingRoomProperties(
        @DefaultValue("150") @Positive int admissionRate) {}
