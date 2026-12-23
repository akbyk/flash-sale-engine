package io.github.akbyk.flashsale.gateway.api;

import io.github.akbyk.flashsale.platform.web.error.Problems;
import java.net.URI;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.server.mvc.handler.GatewayServerResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.servlet.function.HandlerFilterFunction;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Answers for a service that does not. There is no second attempt here, because the first one may have worked: only the
 * client can repeat it safely, with the same Idempotency-Key.
 */
@Component
class ServiceFailures implements HandlerFilterFunction<ServerResponse, ServerResponse> {

    private static final Logger log = LoggerFactory.getLogger(ServiceFailures.class);

    @Override
    public ServerResponse filter(ServerRequest request, HandlerFunction<ServerResponse> next) throws Exception {
        try {
            return next.handle(request);
        } catch (ResourceAccessException e) {
            // No stack trace: during an outage this happens on every request.
            log.warn("No answer from a service: {}", e.toString());
            return answer(
                    request, isTooSlow(e) ? GatewayErrorCode.GATEWAY_TIMEOUT : GatewayErrorCode.SERVICE_UNAVAILABLE);
        }
    }

    /** Too slow to connect means that the service never saw the request, so it counts as unavailable. */
    private static boolean isTooSlow(ResourceAccessException e) {
        return e.getCause() instanceof HttpTimeoutException cause && !(cause instanceof HttpConnectTimeoutException);
    }

    private static ServerResponse answer(ServerRequest request, GatewayErrorCode code) {
        ProblemDetail problem = Problems.of(
                code, "There was no clear answer. Try again; if you sent an Idempotency-Key, use the same one.");
        problem.setInstance(URI.create(request.uri().getRawPath()));
        // Not Spring's own ServerResponse: that one is read-only, and BuyerIdentity may have to add a cookie.
        return GatewayServerResponse.status(code.status())
                .header(HttpHeaders.RETRY_AFTER, "1")
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
