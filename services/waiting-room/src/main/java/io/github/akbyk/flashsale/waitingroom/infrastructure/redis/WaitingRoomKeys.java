package io.github.akbyk.flashsale.waitingroom.infrastructure.redis;

import java.util.UUID;

final class WaitingRoomKeys {

    /** Every open sale, so the admission loop knows where to look. Not tied to one sale, so it has no braces. */
    static final String SALES = "fs:wr:sales";

    private WaitingRoomKeys() {}

    /** The braces are part of the key: Redis Cluster keeps keys with the same text in braces together. */
    static String of(UUID saleId, String name) {
        return "fs:wr:{" + saleId + "}:" + name;
    }
}
