package io.github.akbyk.flashsale.platform.web.request;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Adds the {@code {saleId}} path variable to the MDC. A filter cannot do this, because the path is only
 * matched later. {@link RequestContextFilter} removes the value at the end of the request.
 */
public class SaleIdInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> variables
                && variables.get("saleId") instanceof String saleId) {
            RequestHeaders.validUuid(saleId).ifPresent(id -> MDC.put(MdcKeys.SALE_ID, id));
        }
        return true;
    }
}
