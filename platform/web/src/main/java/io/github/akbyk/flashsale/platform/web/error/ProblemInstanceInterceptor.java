package io.github.akbyk.flashsale.platform.web.error;

import java.net.URI;
import org.springframework.http.HttpRequest;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponse;

/**
 * Sets {@code instance} to the request path. Spring calls this for every problem body, both from
 * controllers and from exception handlers. Spring Framework 7.1 no longer fills the field itself.
 */
public class ProblemInstanceInterceptor implements ErrorResponse.Interceptor {

    @Override
    public void handleError(ProblemDetail problem, ErrorResponse errorResponse, HttpRequest request) {
        if (problem.getInstance() == null) {
            problem.setInstance(URI.create(request.getURI().getRawPath()));
        }
    }

    /** Required by the interface. Spring calls the variant above, which knows the request. */
    @Override
    public void handleError(ProblemDetail problem, ErrorResponse errorResponse) {}
}
