package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import java.util.UUID;

final class InventoryKeys {

    /** Every loaded sale, so the sweeper knows where to look. Not tied to one sale, so it has no braces. */
    static final String SALES = "fs:inv:sales";

    private InventoryKeys() {}

    /** The braces are part of the key: Redis Cluster keeps keys with the same text in braces together. */
    static String of(UUID saleId, String name) {
        return "fs:inv:{" + saleId + "}:" + name;
    }
}
