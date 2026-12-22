package io.github.akbyk.flashsale.platform.testsupport;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.redpanda.RedpandaContainer;

/**
 * Gives a test a real Redpanda (Kafka API). Use it with {@code @Import}.
 *
 * <p>All tests in a JVM share one container, so each test must clean up its own data.
 */
@TestConfiguration(proxyBeanMethods = false)
public class RedpandaTestConfiguration {

    private static final SharedRedpanda CONTAINER = new SharedRedpanda();

    @Bean
    @ServiceConnection
    RedpandaContainer redpandaContainer() {
        return CONTAINER;
    }

    private static final class SharedRedpanda extends RedpandaContainer {

        SharedRedpanda() {
            super(TestImages.get("redpanda"));
        }

        /**
         * Does nothing. Spring Boot stops container beans when a context closes. That would cut off other
         * contexts still using this container and start a new one for each later context.
         * Testcontainers removes the container when the JVM ends.
         */
        @Override
        public void stop() {}
    }
}
