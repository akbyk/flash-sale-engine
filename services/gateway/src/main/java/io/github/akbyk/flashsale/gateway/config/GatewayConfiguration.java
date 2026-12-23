package io.github.akbyk.flashsale.gateway.config;

import static java.nio.charset.StandardCharsets.UTF_8;

import io.github.akbyk.flashsale.gateway.infrastructure.http.ServiceProxy;
import io.github.akbyk.flashsale.platform.security.BuyerCookies;
import io.github.akbyk.flashsale.platform.web.request.RequestHeaders;
import java.net.http.HttpClient.Version;
import java.time.Duration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.boot.http.client.HttpRedirects;
import org.springframework.cloud.gateway.server.mvc.config.GatewayMvcProperties;
import org.springframework.cloud.gateway.server.mvc.filter.HttpHeadersFilter.RequestHttpHeadersFilter;
import org.springframework.cloud.gateway.server.mvc.filter.HttpHeadersFilter.ResponseHttpHeadersFilter;
import org.springframework.cloud.gateway.server.mvc.handler.ProxyExchangeHandlerFunction;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

/**
 * Two ways to forward a request that differ only in their time limit. The limit covers the whole answer, so the normal
 * one would also cut every stream of live updates.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GatewayProperties.class)
class GatewayConfiguration {

    @Bean
    BuyerCookies buyerCookies(GatewayProperties properties) {
        return new BuyerCookies(properties.buyerCookieKey().getBytes(UTF_8));
    }

    @Bean
    ProxyExchangeHandlerFunction forward(
            RestClient.Builder builder,
            GatewayProperties properties,
            GatewayMvcProperties gateway,
            ObjectProvider<RequestHttpHeadersFilter> requestFilters,
            ObjectProvider<ResponseHttpHeadersFilter> responseFilters) {
        RestClient client = client(builder, properties.connectTimeout(), properties.answerTimeout());
        return new ProxyExchangeHandlerFunction(new ServiceProxy(client, gateway), requestFilters, responseFilters);
    }

    @Bean
    ProxyExchangeHandlerFunction forwardStream(
            RestClient.Builder builder,
            GatewayProperties properties,
            GatewayMvcProperties gateway,
            ObjectProvider<RequestHttpHeadersFilter> requestFilters,
            ObjectProvider<ResponseHttpHeadersFilter> responseFilters) {
        RestClient client = client(builder, properties.connectTimeout(), properties.streamTimeout());
        return new ProxyExchangeHandlerFunction(new ServiceProxy(client, gateway), requestFilters, responseFilters);
    }

    /** RequestContextFilter has already set this header. Without this, the client would get it twice. */
    @Bean
    ResponseHttpHeadersFilter oneRequestId() {
        return (headers, response) -> {
            HttpHeaders filtered = HttpHeaders.copyOf(headers);
            filtered.remove(RequestHeaders.REQUEST_ID);
            return filtered;
        };
    }

    private static RestClient client(RestClient.Builder builder, Duration connectTimeout, Duration answerTimeout) {
        // A redirect is an answer for the browser, so the gateway must not follow it.
        HttpClientSettings settings = HttpClientSettings.defaults()
                .withRedirects(HttpRedirects.DONT_FOLLOW)
                .withTimeouts(connectTimeout, answerTimeout);
        // By default this client asks every server to switch to HTTP/2. Our services only speak HTTP/1.1.
        var requestFactory = ClientHttpRequestFactoryBuilder.jdk()
                .withHttpClientCustomizer(client -> client.version(Version.HTTP_1_1))
                .build(settings);
        return builder.requestFactory(requestFactory).build();
    }
}
