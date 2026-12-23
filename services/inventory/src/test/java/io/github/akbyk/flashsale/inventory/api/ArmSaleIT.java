package io.github.akbyk.flashsale.inventory.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(RedisTestConfiguration.class)
class ArmSaleIT {

    private final MockMvcTester mvc;
    private final StringRedisTemplate redis;
    private final UUID saleId = UUID.randomUUID();
    private final String stockKey = "fs:inv:{" + saleId + "}:stock";
    private final String totalKey = "fs:inv:{" + saleId + "}:total";

    ArmSaleIT(@Autowired MockMvcTester mvc, @Autowired StringRedisTemplate redis) {
        this.mvc = mvc;
        this.redis = redis;
    }

    @AfterEach
    void cleanUp() {
        redis.delete(List.of(stockKey, totalKey));
        redis.opsForSet().remove("fs:inv:sales", saleId.toString());
    }

    @Test
    void loadsStockAndTotal() {
        assertThat(arm("{\"total\": 100}")).hasStatus(HttpStatus.NO_CONTENT);

        assertStockAndTotal("100", "100");
    }

    @Test
    void repeatingItDuringTheSaleDoesNotRefillTheStock() {
        arm("{\"total\": 100}");
        redis.opsForValue().decrement(stockKey, 30);

        assertThat(arm("{\"total\": 100}")).hasStatus(HttpStatus.NO_CONTENT);

        assertStockAndTotal("70", "100");
    }

    @Test
    void refusesADifferentTotal() {
        arm("{\"total\": 100}");

        MvcTestResult result = arm("{\"total\": 200}");

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("SALE_ALREADY_ARMED");
        assertStockAndTotal("100", "100");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"total\": 0}", "{\"total\": -1}"})
    void refusesATotalThatIsNotPositive(String body) {
        MvcTestResult result = arm(body);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        assertStockAndTotal(null, null);
    }

    private MvcTestResult arm(String body) {
        return mvc.post()
                .uri("/internal/v1/sales/{saleId}/arm", saleId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private void assertStockAndTotal(String stock, String total) {
        assertThat(redis.opsForValue().get(stockKey)).isEqualTo(stock);
        assertThat(redis.opsForValue().get(totalKey)).isEqualTo(total);
    }
}
