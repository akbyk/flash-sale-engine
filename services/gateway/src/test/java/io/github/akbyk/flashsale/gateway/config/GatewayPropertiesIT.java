package io.github.akbyk.flashsale.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.gateway.server.mvc.config.GatewayMvcProperties;

class GatewayPropertiesIT {

    private static final String PREFIX = "flashsale.gateway.";
    private static final String GOOD_KEY = "fake-test-buyer-cookie-key-do-not-use";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
            .withBean(GatewayMvcProperties.class)
            .withUserConfiguration(GatewayConfiguration.class)
            .withPropertyValues(
                    PREFIX + "waiting-room-url=http://localhost:1",
                    PREFIX + "inventory-url=http://localhost:1",
                    PREFIX + "orders-url=http://localhost:1");

    @Test
    void doesNotStartWithoutAKey() {
        runner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void doesNotStartWithAShortKeyAndDoesNotPrintIt() {
        runner.withPropertyValues(PREFIX + "buyer-cookie-key=short-secret")
                .run(context -> assertThat(context)
                        .getFailure()
                        .hasRootCauseMessage("The buyer-cookie key must have at least 32 bytes")
                        .extracting(Throwables::getStackTrace)
                        .asString()
                        .doesNotContain("short-secret"));
    }

    @Test
    void doesNotPrintTheKey() {
        runner.withPropertyValues(PREFIX + "buyer-cookie-key=" + GOOD_KEY)
                .run(context -> assertThat(
                                context.getBean(GatewayProperties.class).toString())
                        .contains("buyerCookieMaxAge=PT720H")
                        .doesNotContain(GOOD_KEY));
    }
}
