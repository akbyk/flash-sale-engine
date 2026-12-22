package io.github.akbyk.flashsale.platform.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TestImagesTest {

    /** Tests against one version and running another would hide real problems. */
    @ParameterizedTest
    @ValueSource(strings = {"redis", "postgres", "redpanda"})
    void localInfrastructureUsesTheTestedVersions(String name) throws IOException {
        assertThat(Files.readAllLines(Path.of("../../deploy/docker-compose.yml")))
                .map(String::strip)
                .contains("image: " + TestImages.get(name).asCanonicalNameString());
    }
}
