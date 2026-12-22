package io.github.akbyk.flashsale.platform.testsupport;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Gives a test a real PostgreSQL. Use it with {@code @Import}.
 *
 * <p>All tests in a JVM share one container, so each test must clean up its own data.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestConfiguration {

    private static final SharedPostgres CONTAINER = new SharedPostgres();

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return CONTAINER;
    }

    private static final class SharedPostgres extends PostgreSQLContainer {

        SharedPostgres() {
            super(TestImages.get("postgres"));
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
