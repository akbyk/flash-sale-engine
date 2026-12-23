package io.github.akbyk.flashsale.platform.security;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * Signs a text with HMAC-SHA256 and checks it again. The result is {@code text.signature}. The text stays
 * readable for everyone, but only someone with the key can create or change it.
 */
final class HmacSigner {

    private static final String ALGORITHM = "HmacSHA256";
    /** The size of a SHA-256 hash. RFC 2104 advises against shorter keys. */
    private static final int MIN_KEY_BYTES = 32;

    private final String purpose;
    private final SecretKey key;

    /** @param purpose signed together with the text, so a value signed for one purpose is invalid for another */
    HmacSigner(String purpose, byte[] key) {
        if (key.length < MIN_KEY_BYTES) {
            throw new IllegalArgumentException(
                    "The %s key must have at least %d bytes".formatted(purpose, MIN_KEY_BYTES));
        }
        this.purpose = purpose;
        this.key = new SecretKeySpec(key, ALGORITHM);
    }

    String sign(String text) {
        return text + "." + signature(text);
    }

    /** Returns the text if the signature is ours. */
    Optional<String> verify(String signed) {
        int dot = signed.lastIndexOf('.');
        if (dot < 0) {
            return Optional.empty();
        }
        String text = signed.substring(0, dot);
        // String.equals stops at the first difference. Its timing could tell an attacker how much of a
        // guessed signature is right. MessageDigest.isEqual always looks at every byte.
        boolean ours = MessageDigest.isEqual(
                signature(text).getBytes(UTF_8), signed.substring(dot + 1).getBytes(UTF_8));
        return ours ? Optional.of(text) : Optional.empty();
    }

    private String signature(String text) {
        try {
            // A new Mac every time: it keeps state between calls, so threads must not share one.
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            byte[] hash = mac.doFinal((purpose + ":" + text).getBytes(UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Every Java platform must support " + ALGORITHM, e);
        }
    }
}
