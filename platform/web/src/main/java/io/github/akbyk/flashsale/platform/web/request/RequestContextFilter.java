package io.github.akbyk.flashsale.platform.web.request;

import io.github.akbyk.flashsale.platform.web.id.IdGenerator;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gives every request an id, returns it to the caller and puts the request's ids into the MDC, so all
 * log lines of one request can be found together.
 */
public class RequestContextFilter extends OncePerRequestFilter {

    private static final String REQUEST_ID_ATTRIBUTE = RequestContextFilter.class.getName() + ".requestId";

    private final IdGenerator ids;

    public RequestContextFilter(IdGenerator ids) {
        this.ids = ids;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = requestId(request);
        response.setHeader(RequestHeaders.REQUEST_ID, requestId);
        try {
            MDC.put(MdcKeys.REQUEST_ID, requestId);
            // Stand-in until tracing (P4-2) sets the real trace id. Same format: 32 hex characters.
            MDC.put(MdcKeys.TRACE_ID, requestId.replace("-", ""));
            RequestHeaders.validUuid(request.getHeader(RequestHeaders.BUYER_ID))
                    .ifPresent(buyerId -> MDC.put(MdcKeys.BUYER_ID, buyerId));
            chain.doFilter(request, response);
        } finally {
            // Without this, the next request on the same thread would log this request's ids.
            MDC.remove(MdcKeys.REQUEST_ID);
            MDC.remove(MdcKeys.TRACE_ID);
            MDC.remove(MdcKeys.BUYER_ID);
            MDC.remove(MdcKeys.SALE_ID);
        }
    }

    /** An async or error dispatch is the same request on another thread: keep its id, refill the MDC. */
    private String requestId(HttpServletRequest request) {
        if (request.getAttribute(REQUEST_ID_ATTRIBUTE) instanceof String known) {
            return known;
        }
        String requestId = RequestHeaders.validUuid(request.getHeader(RequestHeaders.REQUEST_ID))
                .map(id -> id.toLowerCase(Locale.ROOT))
                .orElseGet(() -> ids.next().toString());
        request.setAttribute(REQUEST_ID_ATTRIBUTE, requestId);
        return requestId;
    }

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }
}
