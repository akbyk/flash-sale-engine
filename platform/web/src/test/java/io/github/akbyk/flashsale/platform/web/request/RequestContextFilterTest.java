package io.github.akbyk.flashsale.platform.web.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.akbyk.flashsale.platform.web.id.IdGenerator;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestContextFilterTest {

    private static final String ID = "0193f3c4-7d1e-7a2b-9c3d-4e5f6a7b8c9d";

    private final RequestContextFilter filter =
            new RequestContextFilter(new IdGenerator(Clock.systemUTC(), new SecureRandom()));
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final Map<String, String> seen = new HashMap<>();
    private final FilterChain recordMdc = (req, res) -> seen.putAll(MDC.getCopyOfContextMap());

    @Test
    void keepsAValidRequestIdAndReturnsIt() throws Exception {
        request.addHeader(RequestHeaders.REQUEST_ID, ID);

        filter.doFilter(request, response, recordMdc);

        assertThat(response.getHeader(RequestHeaders.REQUEST_ID)).isEqualTo(ID);
        assertThat(seen)
                .containsEntry(MdcKeys.REQUEST_ID, ID)
                .containsEntry(MdcKeys.TRACE_ID, "0193f3c47d1e7a2b9c3d4e5f6a7b8c9d");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "abc", "1-1-1-1-1", ID + "\nERROR fake log line"})
    void replacesAnInvalidRequestId(String invalid) throws Exception {
        request.addHeader(RequestHeaders.REQUEST_ID, invalid);

        filter.doFilter(request, response, recordMdc);

        assertThat(seen.get(MdcKeys.REQUEST_ID)).isNotEqualTo(invalid).hasSize(36);
        assertThat(response.getHeader(RequestHeaders.REQUEST_ID)).isEqualTo(seen.get(MdcKeys.REQUEST_ID));
    }

    @Test
    void logsOnlyAValidBuyerId() throws Exception {
        request.addHeader(RequestHeaders.BUYER_ID, "not-a-uuid");
        filter.doFilter(request, response, recordMdc);
        assertThat(seen).doesNotContainKey(MdcKeys.BUYER_ID);

        var valid = new MockHttpServletRequest();
        valid.addHeader(RequestHeaders.BUYER_ID, ID);
        filter.doFilter(valid, response, recordMdc);
        assertThat(seen).containsEntry(MdcKeys.BUYER_ID, ID);
    }

    @Test
    void keepsTheSameIdOnAnAsyncDispatch() throws Exception {
        filter.doFilter(request, response, recordMdc);
        String first = seen.get(MdcKeys.REQUEST_ID);
        seen.clear();

        request.setDispatcherType(DispatcherType.ASYNC);
        filter.doFilter(request, response, recordMdc);

        assertThat(seen).containsEntry(MdcKeys.REQUEST_ID, first);
    }

    @Test
    void clearsTheMdcEvenWhenTheRequestFails() {
        FilterChain failing = (req, res) -> {
            MDC.put(MdcKeys.SALE_ID, ID);
            throw new ServletException("boom");
        };

        assertThatThrownBy(() -> filter.doFilter(request, response, failing)).isInstanceOf(ServletException.class);

        assertThat(MDC.get(MdcKeys.REQUEST_ID)).isNull();
        assertThat(MDC.get(MdcKeys.TRACE_ID)).isNull();
        assertThat(MDC.get(MdcKeys.SALE_ID)).isNull();
    }
}
