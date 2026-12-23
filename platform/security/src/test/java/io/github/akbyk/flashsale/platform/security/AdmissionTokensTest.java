package io.github.akbyk.flashsale.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AdmissionTokensTest {

    private static final Instant EXPIRES_AT = Instant.ofEpochSecond(1_798_000_000);
    private static final AdmissionToken TOKEN = new AdmissionToken(
            UUID.fromString("0193f3c4-7d1e-7a2b-9c3d-4e5f6a7b8c9d"),
            UUID.fromString("0193f3c4-7d1e-7a2b-9c3d-000000000001"),
            UUID.fromString("0193f3c4-7d1e-7a2b-9c3d-000000000002"),
            EXPIRES_AT);

    /** Calculated with Python's hmac module, so this does not just compare our code with itself. */
    private static final String SIGNED =
            "MDE5M2YzYzQtN2QxZS03YTJiLTljM2QtNGU1ZjZhN2I4YzlkfDAxOTNmM2M0LTdkMWUtN2EyYi05YzNkLTAwMDAwMDAwMDAwMXwwMTkzZjNjNC03ZDFlLTdhMmItOWMzZC0wMDAwMDAwMDAwMDJ8MTc5ODAwMDAwMA"
                    + ".f4klfHxoEVLbT3vKDRBkf-TUaYK61Fzbpf94z-KhgDE";

    private final AdmissionTokens tokens = new AdmissionTokens(TestKeys.KEY);

    @Test
    void hasTheDocumentedFormat() {
        assertThat(tokens.sign(TOKEN)).isEqualTo(SIGNED);
        assertThat(tokens.verify(SIGNED)).contains(TOKEN);
    }

    /** A retry after the expiry must still reach reserve.lua, which knows the first answer. */
    @Test
    void stillReadsAnExpiredToken() {
        AdmissionToken expired = new AdmissionToken(TOKEN.saleId(), TOKEN.buyerId(), TOKEN.jti(), Instant.EPOCH);

        assertThat(tokens.verify(tokens.sign(expired))).contains(expired);
    }

    @Test
    void acceptsTwoSecondsOfClockSkew() {
        assertThat(TOKEN.acceptedUntil()).isEqualTo(EXPIRES_AT.plusSeconds(2));
    }

    @Test
    void cutsOffFractionsOfASecond() {
        AdmissionToken precise =
                new AdmissionToken(TOKEN.saleId(), TOKEN.buyerId(), TOKEN.jti(), EXPIRES_AT.plusMillis(999));

        assertThat(precise).isEqualTo(TOKEN);
    }

    @Test
    void rejectsAnotherKey() {
        assertThat(new AdmissionTokens(TestKeys.OTHER_KEY).verify(SIGNED)).isEmpty();
    }

    @Test
    void rejectsABuyerCookieSignedWithTheSameKey() {
        assertThat(tokens.verify(new BuyerCookies(TestKeys.KEY).sign(TOKEN.buyerId())))
                .isEmpty();
    }
}
