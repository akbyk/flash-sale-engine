package io.github.akbyk.flashsale.platform.web.error;

import io.github.akbyk.flashsale.platform.web.request.MdcKeys;
import java.net.URI;
import java.util.Locale;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/** Builds every error body, so all services return the same shape (RFC 9457). */
public final class Problems {

    private static final String TYPE_PREFIX = "https://flash-sale.example/problems/";

    private Problems() {}

    public static ProblemDetail of(ErrorCode code, String detail) {
        return create(code.name(), code.status(), code.title(), detail);
    }

    /** For plain HTTP errors such as 404 or 405, where the status name is the code. */
    static ProblemDetail ofStatus(HttpStatus status, String detail) {
        return create(status.name(), status, status.getReasonPhrase(), detail);
    }

    private static ProblemDetail create(String code, HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(TYPE_PREFIX + code.toLowerCase(Locale.ROOT).replace('_', '-')));
        problem.setTitle(title);
        problem.setProperty("code", code);
        problem.setProperty("traceId", MDC.get(MdcKeys.TRACE_ID));
        return problem;
    }
}
