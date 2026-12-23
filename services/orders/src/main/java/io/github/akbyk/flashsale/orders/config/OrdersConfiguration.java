package io.github.akbyk.flashsale.orders.config;

import java.net.http.HttpClient.Version;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OrdersProperties.class)
class OrdersConfiguration {

    @Bean
    RestClient inventoryRestClient(RestClient.Builder builder, OrdersProperties properties) {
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
