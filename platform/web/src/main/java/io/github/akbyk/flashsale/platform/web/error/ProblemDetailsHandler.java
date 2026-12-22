package io.github.akbyk.flashsale.platform.web.error;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns exceptions into Problem Details. Expected outcomes such as "sold out" do not come through here:
 * they are results, and the controller builds their body with {@link Problems}.
 */
@RestControllerAdvice
public class ProblemDetailsHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ProblemDetailsHandler.class);

    /** One invalid input. The rejected value is left out, because it could be sensitive. */
    public record InvalidField(String field, String message) {}

    /** The client gets a generic message; the cause goes to the log, once. */
    @ExceptionHandler
    ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        log.error("Unexpected failure", ex);
        return respond(internalError(), new HttpHeaders(), ex, request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<InvalidField> errors = ex.getBindingResult().getAllErrors().stream()
                .map(error -> new InvalidField(
                        error instanceof FieldError field ? field.getField() : error.getObjectName(),
                        error.getDefaultMessage()))
                .toList();
        return respond(validationFailed(errors), headers, ex, request);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (ex.isForReturnValue()) {
            // Our own response was invalid, so this is a bug and not the client's mistake.
            return handleUnexpected(ex, request);
        }
        List<InvalidField> errors = ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> new InvalidField(
                                fieldName(error, result.getMethodParameter().getParameterName()),
                                error.getDefaultMessage())))
                .toList();
        return respond(validationFailed(errors), headers, ex, request);
    }

    /** Every other Spring MVC exception ends here, already mapped to an HTTP status. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        if (statusCode.value() == HttpStatus.INTERNAL_SERVER_ERROR.value()) {
            return handleUnexpected(ex, request);
        }
        String detail = body instanceof ProblemDetail original ? original.getDetail() : null;
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        ProblemDetail problem = status == HttpStatus.BAD_REQUEST
                ? Problems.of(CommonErrorCode.MALFORMED_REQUEST, detail)
                : Problems.ofStatus(status, detail);
        return respond(problem, headers, ex, request);
    }

    /** The parent skips writing when the response has already started, for example on an SSE stream. */
    private ResponseEntity<Object> respond(
            ProblemDetail problem, HttpHeaders headers, Exception ex, WebRequest request) {
        return super.handleExceptionInternal(
                ex, problem, headers, HttpStatusCode.valueOf(problem.getStatus()), request);
    }

    private static ProblemDetail internalError() {
        return Problems.of(CommonErrorCode.INTERNAL_ERROR, "Something went wrong on our side.");
    }

    private static ProblemDetail validationFailed(List<InvalidField> errors) {
        ProblemDetail problem = Problems.of(CommonErrorCode.VALIDATION_FAILED, "The request has invalid values.");
        problem.setProperty("errors", errors);
        return problem;
    }

    private static String fieldName(MessageSourceResolvable error, String parameterName) {
        return error instanceof FieldError field ? field.getField() : parameterName;
    }
}
