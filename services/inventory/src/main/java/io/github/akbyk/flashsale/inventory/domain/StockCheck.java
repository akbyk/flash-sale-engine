package io.github.akbyk.flashsale.inventory.domain;

import java.util.Set;
import java.util.UUID;

/**
 * The counters of a sale, and which of the buyers in question had a unit at that same moment.
 *
 * @param holders buyers with a held or a sold unit
 */
public record StockCheck(StockLevel level, Set<UUID> holders) {}
