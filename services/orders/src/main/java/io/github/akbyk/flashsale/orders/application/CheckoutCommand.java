package io.github.akbyk.flashsale.orders.application;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

public record CheckoutCommand(UUID buyerId, UUID saleId, UUID reservationId, String idempotencyKey) {

    /** Tells a repeated request from a different one that uses the same key. */
    public String requestHash() {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest((saleId + "|" + reservationId).getBytes(UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java runtime has SHA-256", e);
        }
    }

    /** The generated version would print the key. */
    @Override
    public String toString() {
        return "CheckoutCommand[buyerId=" + buyerId + ", saleId=" + saleId + ", reservationId=" + reservationId + "]";
    }
}
