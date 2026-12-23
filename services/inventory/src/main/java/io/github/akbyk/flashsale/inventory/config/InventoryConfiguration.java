package io.github.akbyk.flashsale.inventory.config;

import static java.nio.charset.StandardCharsets.UTF_8;

import io.github.akbyk.flashsale.platform.security.AdmissionTokens;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(InventoryProperties.class)
class InventoryConfiguration {

    @Bean
    AdmissionTokens admissionTokens(InventoryProperties properties) {
        return new AdmissionTokens(properties.admissionTokenKey().getBytes(UTF_8));
    }
}
