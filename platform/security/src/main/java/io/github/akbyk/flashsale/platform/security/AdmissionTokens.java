package io.github.akbyk.flashsale.platform.security;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/** Turns admission tokens into their signed form and back (docs/design.md §6.2). */
public final class AdmissionTokens {

    private final HmacSigner signer;

    /** @param key at least 32 bytes, the same in waiting-room and inventory */
    public AdmissionTokens(byte[] key) {
        this.signer = new HmacSigner("admission-token", key);
    }

    public String sign(AdmissionToken token) {
        String fields = "%s|%s|%s|%d"
                .formatted(
                        token.saleId(),
                        token.buyerId(),
                        token.jti(),
                        token.expiresAt().getEpochSecond());
        return signer.sign(Base64.getUrlEncoder().withoutPadding().encodeToString(fields.getBytes(UTF_8)));
    }

    /**
     * Returns the token if we signed it, <b>even if it has expired</b>. A buyer who retries a successful
     * reservation must get the first answer again, also after the token's time is up. Only reserve.lua can
     * tell a retry from a new attempt, so it checks {@link AdmissionToken#acceptedUntil()}.
     */
    public Optional<AdmissionToken> verify(String signed) {
        return signer.verify(signed).map(AdmissionTokens::parse);
    }

    /** Runs only after the signature check, so the content is known to be ours and well-formed. */
    private static AdmissionToken parse(String text) {
        String[] fields = new String(Base64.getUrlDecoder().decode(text), UTF_8).split("\\|");
        return new AdmissionToken(
                UUID.fromString(fields[0]),
                UUID.fromString(fields[1]),
                UUID.fromString(fields[2]),
                Instant.ofEpochSecond(Long.parseLong(fields[3])));
    }
}
