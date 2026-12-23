package io.github.akbyk.flashsale.inventory.api.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

public record StockCheckRequest(@NotNull List<@NotNull UUID> buyerIds) {}
