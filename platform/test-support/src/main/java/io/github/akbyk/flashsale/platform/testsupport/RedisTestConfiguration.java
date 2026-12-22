package io.github.akbyk.flashsale.platform.testsupport;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;

/**
 * Gives a test a real Redis. Use it with {@code @Import}.
 *
 * <p>All tests in a JVM share one container, so each test must clean up its own data.
 */
@TestConfiguration(proxyBeanMethods = false)
public class RedisTestConfiguration {

    private static final SharedRedis CONTAINER = new SharedRedis();

    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redisContainer() {
        return CONTAINER;
    }

    private static final class SharedRedis extends GenericContainer<SharedRedis> {

        SharedRedis() {
            super(TestImages.get("redis"));
            withExposedPorts(6379);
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
