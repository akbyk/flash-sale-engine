package io.github.akbyk.flashsale.waitingroom.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(RedisTestConfiguration.class)
class QueueIT {

    private static final String QUEUE = "/api/v1/sales/{saleId}/queue";

    private final MockMvcTester mvc;
    private final StringRedisTemplate redis;
    private final UUID saleId = UUID.randomUUID();
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();

    QueueIT(@Autowired MockMvcTester mvc, @Autowired StringRedisTemplate redis) {
        this.mvc = mvc;
        this.redis = redis;
    }

    @AfterEach
    void cleanUp() {
        redis.opsForSet().remove("fs:wr:sales", saleId.toString());
        redis.delete(redis.keys("fs:wr:{" + saleId + "}:*"));
    }

    @Test
    void buyersJoinAndSeeTheirPlace() {
        change("open", HttpStatus.NO_CONTENT);

        MvcTestResult joined = join(first);

        assertThat(joined).hasStatus(HttpStatus.ACCEPTED);
        assertThat(joined).bodyJson().isStrictlyEqualTo(waiting(1));
        join(second);
        assertThat(join(second)).bodyJson().isStrictlyEqualTo(waiting(2));
        assertStatus(second, waiting(2));
        assertStatus(UUID.randomUUID(), "{\"status\": \"NOT_IN_QUEUE\"}");
    }

    @Test
    void leavingMovesTheOthersUpAndJoiningAgainStartsAtTheBack() {
        change("open", HttpStatus.NO_CONTENT);
        join(first);
        join(second);

        assertThat(leave(first)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(leave(first)).hasStatus(HttpStatus.NO_CONTENT);

        assertStatus(first, "{\"status\": \"NOT_IN_QUEUE\"}");
        assertStatus(second, waiting(1));
        assertThat(join(first)).bodyJson().isStrictlyEqualTo(waiting(2));
    }

    @Test
    void aSaleOpensOnceAndEndsForGood() {
        assertProblem(join(first), 404, "SALE_NOT_FOUND");
        assertProblem(status(first), 404, "SALE_NOT_FOUND");
        assertProblem(change("close", HttpStatus.NOT_FOUND), 404, "SALE_NOT_FOUND");

        change("open", HttpStatus.NO_CONTENT);
        join(first);
        change("open", HttpStatus.NO_CONTENT);
        assertStatus(first, waiting(1));

        change("close", HttpStatus.NO_CONTENT);
        change("close", HttpStatus.NO_CONTENT);
        assertProblem(change("open", HttpStatus.CONFLICT), 409, "SALE_NOT_LIVE");
        assertProblem(join(second), 409, "SALE_NOT_LIVE");
        assertStatus(first, "{\"status\": \"SALE_ENDED\"}");
    }

    @Test
    void whileAllUnitsAreHeldThereIsNoEstimate() {
        change("open", HttpStatus.NO_CONTENT);
        join(first);
        redis.opsForHash().put("fs:wr:{" + saleId + "}:loop", "allUnitsHeld", "1");

        assertStatus(first, """
                {"status": "WAITING", "allUnitsHeld": true, "position": 1, "pollAfterSeconds": 1}""");
    }

    @Test
    void aSoldOutSaleTakesNobody() {
        change("open", HttpStatus.NO_CONTENT);
        join(first);
        redis.opsForValue().set("fs:wr:{" + saleId + "}:state", "SOLD_OUT");

        assertStatus(first, "{\"status\": \"SOLD_OUT\"}");
        assertProblem(join(second), 409, "SOLD_OUT");
        assertProblem(change("open", HttpStatus.CONFLICT), 409, "SALE_NOT_LIVE");
    }

    @Test
    void anExpiredAdmissionIsReportedAndJoiningAgainStartsAtTheBack() {
        change("open", HttpStatus.NO_CONTENT);
        redis.opsForHash()
                .putAll(
                        "fs:wr:{" + saleId + "}:admitted:" + first,
                        Map.of("jti", UUID.randomUUID().toString(), "expiresAt", "1000"));
        assertStatus(first, "{\"status\": \"ADMISSION_EXPIRED\"}");

        join(second);
        assertThat(join(first)).bodyJson().isStrictlyEqualTo(waiting(2));
        assertStatus(first, waiting(2));
    }

    @Test
    void theBuyerIdIsRequired() {
        assertProblem(mvc.post().uri(QUEUE, saleId).exchange(), 400, "MALFORMED_REQUEST");
    }

    private MvcTestResult change(String action, HttpStatus expected) {
        MvcTestResult result = mvc.post()
                .uri("/internal/v1/sales/{saleId}/{action}", saleId, action)
                .exchange();
        assertThat(result).hasStatus(expected);
        return result;
    }

    private MvcTestResult join(UUID buyerId) {
        return mvc.post().uri(QUEUE, saleId).header("X-Buyer-Id", buyerId).exchange();
    }

    private MvcTestResult status(UUID buyerId) {
        return mvc.get()
                .uri(QUEUE + "/me", saleId)
                .header("X-Buyer-Id", buyerId)
                .exchange();
    }

    private MvcTestResult leave(UUID buyerId) {
        return mvc.delete()
                .uri(QUEUE + "/me", saleId)
                .header("X-Buyer-Id", buyerId)
                .exchange();
    }

    private void assertStatus(UUID buyerId, String expected) {
        MvcTestResult result = status(buyerId);
        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().isStrictlyEqualTo(expected);
    }

    private static String waiting(int position) {
        return "{\"status\": \"WAITING\", \"allUnitsHeld\": false, \"position\": " + position
                + ", \"estimatedWaitSeconds\": 1, \"pollAfterSeconds\": 1}";
    }

    private static void assertProblem(MvcTestResult result, int status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
    }
}
