package io.github.akbyk.flashsale.inventory.api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ArmRequest(@NotNull @Positive Integer total) {}
