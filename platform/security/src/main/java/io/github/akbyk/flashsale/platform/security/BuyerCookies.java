package io.github.akbyk.flashsale.platform.security;

import java.util.Optional;
import java.util.UUID;

/** Creates and checks the value of the {@code fs_buyer} cookie (docs/design.md §6.1). */
public final class BuyerCookies {

    private final HmacSigner signer;

    /** @param key at least 32 bytes, known only to the gateway */
    public BuyerCookies(byte[] key) {
        this.signer = new HmacSigner("buyer-cookie", key);
    }

    public String sign(UUID buyerId) {
        return signer.sign(buyerId.toString());
    }

    /** Returns the buyer id if we signed it. */
    public Optional<UUID> verify(String cookieValue) {
        return signer.verify(cookieValue).map(UUID::fromString);
    }
}
