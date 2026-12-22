package io.github.akbyk.flashsale.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.platform.web.error.ErrorCode;
import io.github.akbyk.flashsale.platform.web.error.Problems;
import io.github.akbyk.flashsale.platform.web.request.MdcKeys;
import io.github.akbyk.flashsale.platform.web.request.RequestHeaders;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Uses a small service that only adds the dependency, the way real services will. */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class PlatformWebIT {

    private static final String ID = "0193f3c4-7d1e-7a2b-9c3d-4e5f6a7b8c9d";

    private final MockMvcTester mvc;

    PlatformWebIT(@Autowired MockMvcTester mvc) {
        this.mvc = mvc;
    }

    @Test
    void businessErrorHasTheDocumentedShape() {
        MvcTestResult result = mvc.get()
                .uri("/sales/{saleId}/reservations", ID)
                .header(RequestHeaders.REQUEST_ID, ID)
                .exchange();

        assertThat(result)
                .hasStatus(HttpStatus.CONFLICT)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .hasHeader(RequestHeaders.REQUEST_ID, ID)
                .bodyJson()
                .isStrictlyEqualTo("""
                        {
                          "type": "https://flash-sale.example/problems/sold-out",
                          "title": "Sold out",
                          "status": 409,
                          "code": "SOLD_OUT",
                          "detail": "Nothing left.",
                          "instance": "/sales/0193f3c4-7d1e-7a2b-9c3d-4e5f6a7b8c9d/reservations",
                          "traceId": "0193f3c47d1e7a2b9c3d4e5f6a7b8c9d"
                        }
                        """);
    }

    @Test
    void unexpectedFailureHidesTheCauseAndLogsItOnce(CapturedOutput output) {
        MvcTestResult result = mvc.get().uri("/boom").exchange();

        assertProblem(result, HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR");
        assertThat(result).bodyText().doesNotContain("secret-cause");
        assertThat(output.getAll().split("IllegalStateException: secret-cause", -1))
                .hasSize(2);
    }

    @Test
    void invalidBodyFieldIsNamed() {
        MvcTestResult result = post("{\"quantity\": 0}");

        assertProblem(result, HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_FAILED");
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("quantity");
        assertThat(result).bodyJson().extractingPath("$.errors[0].message").isEqualTo("must be greater than 0");
    }

    @Test
    void invalidParameterIsNamed() {
        MvcTestResult result = mvc.get().uri("/page?size=-1").exchange();

        assertProblem(result, HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_FAILED");
        assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("size");
    }

    @Test
    void unreadableRequestsAreMalformed() {
        assertProblem(post("{broken"), HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST");
        assertProblem(mvc.get().uri("/page").exchange(), HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST");
        assertProblem(mvc.get().uri("/sales/nope/mdc").exchange(), HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST");
    }

    @Test
    void otherHttpErrorsUseTheStatusName() {
        assertProblem(mvc.get().uri("/missing").exchange(), HttpStatus.NOT_FOUND, "NOT_FOUND");
        assertProblem(mvc.delete().uri("/boom").exchange(), HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED");
        assertProblem(
                mvc.post()
                        .uri("/orders")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("x")
                        .exchange(),
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void saleAndBuyerAreInTheMdc() {
        assertThat(mvc.get().uri("/sales/{saleId}/mdc", ID).header(RequestHeaders.BUYER_ID, ID))
                .hasStatusOk()
                .bodyJson()
                .isLenientlyEqualTo("{\"saleId\": \"%s\", \"buyerId\": \"%s\"}".formatted(ID, ID));
    }

    private MvcTestResult post(String body) {
        return mvc.post()
                .uri("/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private static void assertProblem(MvcTestResult result, HttpStatus status, String code) {
        assertThat(result).hasStatus(status).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
        assertThat(result).bodyJson().extractingPath("$.traceId").asString().matches("[0-9a-f]{32}");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.instance")
                .isEqualTo(result.getRequest().getRequestURI());
    }

    enum TestErrorCode implements ErrorCode {
        SOLD_OUT;

        @Override
        public HttpStatus status() {
            return HttpStatus.CONFLICT;
        }

        @Override
        public String title() {
            return "Sold out";
        }
    }

    record OrderRequest(@Positive int quantity) {}

    @SpringBootApplication
    static class TestApplication {

        @RestController
        static class TestController {

            @GetMapping("/sales/{saleId}/reservations")
            ResponseEntity<ProblemDetail> soldOut() {
                return ResponseEntity.of(Problems.of(TestErrorCode.SOLD_OUT, "Nothing left."))
                        .build();
            }

            @GetMapping("/sales/{saleId}/mdc")
            Map<String, String> mdc(@PathVariable UUID saleId) {
                return Map.of("saleId", MDC.get(MdcKeys.SALE_ID), "buyerId", MDC.get(MdcKeys.BUYER_ID));
            }

            @GetMapping("/boom")
            void boom() {
                throw new IllegalStateException("secret-cause");
            }

            @GetMapping("/page")
            void page(@RequestParam @Positive int size) {}

            @PostMapping("/orders")
            void order(@Valid @RequestBody OrderRequest request) {}
        }
    }
}
