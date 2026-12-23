package io.github.akbyk.flashsale.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BuyerCookiesTest {

    private static final UUID BUYER = UUID.fromString("0193f3c4-7d1e-7a2b-9c3d-000000000001");

    /** Calculated with Python's hmac module, so this does not just compare our code with itself. */
    private static final String SIGNED = BUYER + ".CrvBurkH00F4sd8paDyPlEGtqaE6ubffKs3kGW-v-ys";

    private final BuyerCookies cookies = new BuyerCookies(TestKeys.KEY);

    @Test
    void hasTheDocumentedFormat() {
        assertThat(cookies.sign(BUYER)).isEqualTo(SIGNED);
        assertThat(cookies.verify(SIGNED)).contains(BUYER);
    }

    @Test
    void rejectsAnotherBuyerIdWithTheSameSignature() {
        assertThat(cookies.verify(SIGNED.replace("000000000001", "000000000002")))
                .isEmpty();
    }

    @Test
    void rejectsAnotherKey() {
        assertThat(new BuyerCookies(TestKeys.OTHER_KEY).verify(SIGNED)).isEmpty();
    }

    @Test
    void rejectsAnAdmissionTokenSignedWithTheSameKey() {
        AdmissionToken token = new AdmissionToken(BUYER, BUYER, BUYER, Instant.EPOCH);

        assertThat(cookies.verify(new AdmissionTokens(TestKeys.KEY).sign(token)))
                .isEmpty();
    }
}
