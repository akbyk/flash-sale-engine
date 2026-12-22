package io.github.akbyk.flashsale.platform.testsupport;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * What every service must do once it has started. A service runs these checks by extending this class in its root
 * package, where Spring Boot finds the application class by itself.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import(ServiceSmokeTest.ThreadProbe.class)
public abstract class ServiceSmokeTest {

    @Test
    void isAliveAndReady(@Autowired RestTestClient client) {
        for (String probe : new String[] {"liveness", "readiness"}) {
            client.get()
                    .uri("/actuator/health/{probe}", probe)
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody()
                    .jsonPath("$.status")
                    .isEqualTo("UP");
        }
    }

    /** Needs a real server: MockMvc would run the request on the test's own thread. */
    @Test
    void handlesRequestsOnVirtualThreads(@Autowired RestTestClient client) {
        client.get()
                .uri(ThreadProbe.PATH)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(Boolean.class)
                .isEqualTo(true);
    }

    @Test
    void answersUnknownPathsWithProblemDetails(@Autowired RestTestClient client) {
        client.get()
                .uri("/no-such-path")
                .exchange()
                .expectStatus()
                .isNotFound()
                .expectHeader()
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.code")
                .isEqualTo("NOT_FOUND")
                .jsonPath("$.traceId")
                .isNotEmpty();
    }

    /** Exists only in tests, because only the server knows which thread handled a request. */
    @TestConfiguration(proxyBeanMethods = false)
    @RestController
    static class ThreadProbe {

        static final String PATH = "/test/runs-on-virtual-thread";

        @GetMapping(PATH)
        boolean runsOnVirtualThread() {
            return Thread.currentThread().isVirtual();
        }
    }
}
