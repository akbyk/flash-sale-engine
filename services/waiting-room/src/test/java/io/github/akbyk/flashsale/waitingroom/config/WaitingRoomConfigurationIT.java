package io.github.akbyk.flashsale.waitingroom.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class WaitingRoomConfigurationIT {

    private static final String PREFIX = "flashsale.waiting-room.";
    private static final String GOOD_KEY = "fake-test-admission-token-key-do-not-use";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
            .withUserConfiguration(WaitingRoomConfiguration.class)
            .withPropertyValues(PREFIX + "inventory-url=http://localhost:1");

    @Test
    void doesNotStartWithoutAKey() {
        runner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void doesNotStartWithAShortKeyAndDoesNotPrintIt() {
        runner.withPropertyValues(PREFIX + "admission-token-key=short-secret")
                .run(context -> assertThat(context)
                        .getFailure()
                        .hasRootCauseMessage("The admission-token key must have at least 32 bytes")
                        .extracting(Throwables::getStackTrace)
                        .asString()
                        .doesNotContain("short-secret"));
    }

    @Test
    void doesNotPrintTheKey() {
        withKey()
                .run(context -> assertThat(
                                context.getBean(WaitingRoomProperties.class).toString())
                        .contains("admissionRate=150")
                        .doesNotContain(GOOD_KEY));
    }

    /** Inventory remembers a used token for 120 s. */
    @Test
    void aTokenMustNotLiveLongerThanInventoryRemembersIt() {
        withKey()
                .withPropertyValues(PREFIX + "admission-duration=120s")
                .run(context -> assertThat(context).hasFailed());
    }

    @ParameterizedTest
    @CsvSource({"150, 100ms, 30", "10, 100ms, 2", "1, 100ms, 1"})
    void aRoundCanMakeUpForOneLateRound(String rate, String interval, int buyers) {
        withKey()
                .withPropertyValues(PREFIX + "admission-rate=" + rate, PREFIX + "admission-interval=" + interval)
                .run(context -> assertThat(
                                context.getBean(WaitingRoomProperties.class).maxBuyersPerRound())
                        .isEqualTo(buyers));
    }

    private ApplicationContextRunner withKey() {
        return runner.withPropertyValues(PREFIX + "admission-token-key=" + GOOD_KEY);
    }
}
