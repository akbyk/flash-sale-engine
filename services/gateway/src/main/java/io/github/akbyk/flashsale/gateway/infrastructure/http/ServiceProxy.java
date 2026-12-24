package io.github.akbyk.flashsale.gateway.infrastructure.http;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.server.mvc.config.GatewayMvcProperties;
import org.springframework.cloud.gateway.server.mvc.handler.RestClientProxyExchange;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;

/**
 * Sends a request on to a service and copies the answer back. A stream can break on either
 * side, and only one of them is a problem: a browser that leaves is normal and must not fill the log.
 */
public class ServiceProxy extends RestClientProxyExchange {

    private static final Logger log = LoggerFactory.getLogger(ServiceProxy.class);

    public ServiceProxy(RestClient restClient, GatewayMvcProperties properties) {
        super(restClient, properties);
    }

    @Override
    protected int copyResponseBody(ClientHttpResponse answer, InputStream fromService, OutputStream toBrowser)
            throws IOException {
        try {
            return super.copyResponseBody(answer, fromService, toBrowser);
        } catch (AsyncRequestNotUsableException browserLeft) {
            // Spring throws this when writing to the browser fails, and ignores it later. The library now closes the
            // connection to the service, so the service notices it too.
            throw browserLeft;
        } catch (IOException serviceFailed) {
            if (!MediaType.TEXT_EVENT_STREAM.equalsTypeAndSubtype(
                    answer.getHeaders().getContentType())) {
                throw serviceFailed;
            }
            // The start of the stream is already sent, so an error answer is impossible. End it: browsers then
            // connect again by themselves.
            log.warn("A service broke off a live stream: {}", serviceFailed.toString());
            return 0;
        }
    }
}
