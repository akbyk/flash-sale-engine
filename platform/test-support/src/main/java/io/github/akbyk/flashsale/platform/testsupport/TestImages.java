package io.github.akbyk.flashsale.platform.testsupport;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.Properties;
import org.testcontainers.utility.DockerImageName;

/** Reads the pinned image versions from {@code test-images.properties}. */
final class TestImages {

    private static final Properties IMAGES = load();

    private TestImages() {}

    static DockerImageName get(String name) {
        return DockerImageName.parse(
                Objects.requireNonNull(IMAGES.getProperty(name), () -> "No test image named " + name));
    }

    private static Properties load() {
        try (InputStream file = TestImages.class.getResourceAsStream("/test-images.properties")) {
            Properties images = new Properties();
            images.load(file);
            return images;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
