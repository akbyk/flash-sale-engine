package io.github.akbyk.flashsale.waitingroom.config;

import static java.nio.charset.StandardCharsets.UTF_8;

import io.github.akbyk.flashsale.platform.security.AdmissionTokens;
import java.net.http.HttpClient.Version;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WaitingRoomProperties.class)
class WaitingRoomConfiguration {

    @Bean
    AdmissionTokens admissionTokens(WaitingRoomProperties properties) {
        return new AdmissionTokens(properties.admissionTokenKey().getBytes(UTF_8));
    }

    @Bean
    RestClient inventoryRestClient(RestClient.Builder builder, WaitingRoomProperties properties) {
        HttpClientSettings settings = HttpClientSettings.defaults()
                .withTimeouts(properties.inventoryTimeout(), properties.inventoryTimeout());
        // By default this client asks every server to switch to HTTP/2. Our services only speak HTTP/1.1.
        var requestFactory = ClientHttpRequestFactoryBuilder.jdk()
                .withHttpClientCustomizer(client -> client.version(Version.HTTP_1_1))
                .build(settings);
        return builder.baseUrl(properties.inventoryUrl())
                .requestFactory(requestFactory)
                .build();
    }
}
