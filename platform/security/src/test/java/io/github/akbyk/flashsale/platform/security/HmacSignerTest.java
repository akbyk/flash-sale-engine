package io.github.akbyk.flashsale.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HmacSignerTest {

    private static final String BASE64URL = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

    private final HmacSigner signer = new HmacSigner("test", TestKeys.KEY);

    @Test
    void returnsTheSignedText() {
        assertThat(signer.verify(signer.sign("a.b|c"))).contains("a.b|c");
    }

    /** Tries every other letter in every position, in the text and in the signature. */
    @Test
    void rejectsEveryChangedCharacter() {
        String signed = signer.sign("text");

        for (int i = 0; i < signed.length(); i++) {
            for (char c : BASE64URL.toCharArray()) {
                String changed = signed.substring(0, i) + c + signed.substring(i + 1);
                if (!changed.equals(signed)) {
                    assertThat(signer.verify(changed)).as(changed).isEmpty();
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ".", "..", "text", "text.", ".text", "text.signature", "té✓.\uD800"})
    void rejectsMalformedInput(String input) {
        assertThat(signer.verify(input)).isEmpty();
    }

    @Test
    void rejectsAShortenedOrExtendedSignature() {
        String signed = signer.sign("text");

        assertThat(signer.verify(signed.substring(0, signed.length() - 1))).isEmpty();
        assertThat(signer.verify(signed + "A")).isEmpty();
        assertThat(signer.verify(signed + "=")).isEmpty();
    }

    @Test
    void rejectsAnotherKeyOrPurpose() {
        String signed = signer.sign("text");

        assertThat(new HmacSigner("test", TestKeys.OTHER_KEY).verify(signed)).isEmpty();
        assertThat(new HmacSigner("other", TestKeys.KEY).verify(signed)).isEmpty();
    }

    @Test
    void refusesAShortKeyWithoutRevealingIt() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HmacSigner("test", "short-secret".getBytes()))
                .withMessage("The test key must have at least 32 bytes");
    }

    @Test
    void canBeSharedBetweenThreads() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Boolean>> results = IntStream.range(0, 500)
                    .mapToObj(i -> executor.submit((Callable<Boolean>) () -> {
                        start.await();
                        String text = "text-" + i;
                        for (int round = 0; round < 50; round++) {
                            if (!signer.verify(signer.sign(text)).equals(Optional.of(text))) {
                                return false;
                            }
                        }
                        return true;
                    }))
                    .toList();
            start.countDown();

            for (Future<Boolean> result : results) {
                assertThat(result.get()).isTrue();
            }
        }
    }
}
