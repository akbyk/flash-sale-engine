package io.github.akbyk.flashsale.platform.security;

import static java.nio.charset.StandardCharsets.UTF_8;

final class TestKeys {

    static final byte[] KEY = "fake-key-for-tests-only-32-bytes".getBytes(UTF_8);
    static final byte[] OTHER_KEY = "another-fake-key-only-for-tests!".getBytes(UTF_8);

    private TestKeys() {}
}
