package io.github.akbyk.flashsale.inventory.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class InventoryConfigurationIT {

    private static final String KEY = "flashsale.inventory.admission-token-key=";
    private static final String GOOD_KEY = "fake-test-admission-token-key-do-not-use";

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(InventoryConfiguration.class);

    @Test
    void doesNotStartWithoutAKey() {
        runner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void doesNotStartWithAShortKeyAndDoesNotPrintIt() {
        runner.withPropertyValues(KEY + "short-secret")
                .run(context -> assertThat(context)
                        .getFailure()
                        .hasRootCauseMessage("The admission-token key must have at least 32 bytes")
                        .extracting(Throwables::getStackTrace)
                        .asString()
                        .doesNotContain("short-secret"));
    }

    @Test
    void holdsLastSixtySecondsByDefault() {
        runner.withPropertyValues(KEY + GOOD_KEY)
                .run(context -> assertThat(
                                context.getBean(InventoryProperties.class).holdDuration())
                        .isEqualTo(Duration.ofSeconds(60)));
    }

    @Test
    void doesNotPrintTheKey() {
        assertThat(new InventoryProperties(
                                GOOD_KEY,
                                Duration.ofSeconds(60),
                                Duration.ofMinutes(5),
                                Duration.ofMillis(500),
                                32,
                                Duration.ofSeconds(1))
                        .toString())
                .doesNotContain(GOOD_KEY);
    }
}
