package io.github.akbyk.flashsale.platform.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.containers.GenericContainer;

class SharedContainersIT {

    /** If closing the first context stopped the containers, the second one would get new container ids. */
    @Test
    void containersWorkAndSurviveAClosedContext() throws Exception {
        Map<String, String> first;
        try (ConfigurableApplicationContext context = start()) {
            assertAllReachable(context);
            first = containerIds(context);
        }

        try (ConfigurableApplicationContext context = start()) {
            assertAllReachable(context);
            assertThat(containerIds(context)).hasSize(3).isEqualTo(first);
        }
    }

    private static ConfigurableApplicationContext start() {
        // No web server: this test does not need one, and it would take port 8080.
        return new SpringApplicationBuilder(TestApplication.class)
                .web(WebApplicationType.NONE)
                .run();
    }

    private static Map<String, String> containerIds(ConfigurableApplicationContext context) {
        return context.getBeansOfType(GenericContainer.class).entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey, entry -> entry.getValue().getContainerId()));
    }

    private static void assertAllReachable(ConfigurableApplicationContext context) throws Exception {
        String value = UUID.randomUUID().toString();

        StringRedisTemplate redis = context.getBean(StringRedisTemplate.class);
        redis.opsForValue().set(value, "stored");
        assertThat(redis.opsForValue().getAndDelete(value)).isEqualTo("stored");

        JdbcClient jdbc = context.getBean(JdbcClient.class);
        assertThat(jdbc.sql("show server_version").query(String.class).single()).startsWith("17.");

        assertThat(sendAndReceive(context, value)).isEqualTo(value);
    }

    @SuppressWarnings("unchecked")
    private static String sendAndReceive(ConfigurableApplicationContext context, String value) throws Exception {
        KafkaTemplate<String, String> kafka = context.getBean(KafkaTemplate.class);
        kafka.setConsumerFactory(context.getBean(ConsumerFactory.class));
        String topic = "test-" + value;
        var sent = kafka.send(topic, value).get(30, TimeUnit.SECONDS).getRecordMetadata();
        return kafka.receive(topic, sent.partition(), sent.offset(), Duration.ofSeconds(30))
                .value();
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import({RedisTestConfiguration.class, PostgresTestConfiguration.class, RedpandaTestConfiguration.class})
    static class TestApplication {}
}
