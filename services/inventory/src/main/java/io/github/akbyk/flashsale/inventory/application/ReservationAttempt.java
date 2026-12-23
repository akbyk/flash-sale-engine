package io.github.akbyk.flashsale.inventory.application;

import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import java.time.Instant;
import java.util.UUID;

/**
 * @param token its signature, sale and buyer are already checked, but not its expiry
 * @param reservationId used only if this attempt gets a unit
 */
public record ReservationAttempt(
        AdmissionToken token, String idempotencyKey, UUID reservationId, Instant now, Instant holdExpiresAt) {}
