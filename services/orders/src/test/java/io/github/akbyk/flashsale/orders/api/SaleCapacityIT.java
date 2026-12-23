package io.github.akbyk.flashsale.orders.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.akbyk.flashsale.platform.testsupport.PostgresTestConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class SaleCapacityIT {

    private static final String TERMS = "{\"totalStock\": 100, \"priceMinor\": 249900, \"currency\": \"TRY\"}";

    private final MockMvcTester mvc;
    private final JdbcClient jdbc;
    private final UUID saleId = UUID.randomUUID();

    SaleCapacityIT(@Autowired MockMvcTester mvc, @Autowired JdbcClient jdbc) {
        this.mvc = mvc;
        this.jdbc = jdbc;
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("delete from sale_capacity where sale_id = ?").param(saleId).update();
    }

    @Test
    void repeatingItDuringTheSaleKeepsTheCounter() {
        assertThat(setCapacity(TERMS)).hasStatus(HttpStatus.NO_CONTENT);
        setCommitted(30);

        assertThat(setCapacity(TERMS)).hasStatus(HttpStatus.NO_CONTENT);

        assertThat(committed()).isEqualTo(30);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"totalStock\": 200, \"priceMinor\": 249900, \"currency\": \"TRY\"}",
                "{\"totalStock\": 100, \"priceMinor\": 1, \"currency\": \"TRY\"}",
                "{\"totalStock\": 100, \"priceMinor\": 249900, \"currency\": \"EUR\"}"
            })
    void refusesOtherTermsForTheSameSale(String otherTerms) {
        setCapacity(TERMS);

        MvcTestResult result = setCapacity(otherTerms);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("SALE_ALREADY_ARMED");
        assertThat(setCapacity(TERMS)).hasStatus(HttpStatus.NO_CONTENT);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"totalStock\": 0, \"priceMinor\": 1, \"currency\": \"TRY\"}",
                "{\"totalStock\": 1, \"priceMinor\": -1, \"currency\": \"TRY\"}",
                "{\"totalStock\": 1, \"priceMinor\": 1, \"currency\": \"lira\"}"
            })
    void refusesInvalidTerms(String body) {
        MvcTestResult result = setCapacity(body);

        assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
    }

    /** The last line of defence against overselling, whatever the code does. */
    @Test
    void theDatabaseRefusesToCountMoreThanTheStock() {
        setCapacity(TERMS);
        setCommitted(100);

        assertThatThrownBy(() -> setCommitted(101))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("committed_within_stock");
        assertThatThrownBy(() -> setCommitted(-1)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(committed()).isEqualTo(100);
    }

    private MvcTestResult setCapacity(String body) {
        return mvc.put()
                .uri("/internal/v1/sales/{saleId}/capacity", saleId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private void setCommitted(int committed) {
        jdbc.sql("update sale_capacity set committed = ? where sale_id = ?")
                .param(committed)
                .param(saleId)
                .update();
    }

    private int committed() {
        return jdbc.sql("select committed from sale_capacity where sale_id = ?")
                .param(saleId)
                .query(Integer.class)
                .single();
    }
}
