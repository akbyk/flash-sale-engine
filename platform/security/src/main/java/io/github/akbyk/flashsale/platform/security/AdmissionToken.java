package io.github.akbyk.flashsale.platform.security;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Says that this buyer may try to reserve in this sale.
 *
 * @param jti the token's own id, burned when the token leads to a hold
 * @param expiresAt whole seconds; fractions are cut off, because the signed form does not carry them
 */
public record AdmissionToken(UUID saleId, UUID buyerId, UUID jti, Instant expiresAt) {

    /** The clocks of the service that signs and the service that checks may differ by this much. */
    private static final Duration CLOCK_SKEW = Duration.ofSeconds(2);

    public AdmissionToken {
        expiresAt = expiresAt.truncatedTo(ChronoUnit.SECONDS);
    }

    /** From this moment on, the token can no longer create a hold. */
    public Instant acceptedUntil() {
        return expiresAt.plus(CLOCK_SKEW);
    }
}
