package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

class StockScriptIT extends ScriptTest {

    StockScriptIT(@Autowired StringRedisTemplate redis) {
        super(redis);
    }

    @Test
    void aSaleThatWasNeverLoadedHasNoAnswer() {
        assertThat(stock("buyer:b1")).isEmpty();
    }

    @Test
    void missingCountersAreZero() {
        redis.opsForValue().set(sale + "total", "5");

        assertThat(stock()).containsExactly("5", "0", "0", "0");
    }

    @Test
    void saysForEachBuyerWhetherTheyHaveAUnit() {
        redis.opsForValue().set(sale + "total", "5");
        counters(3, 1, 0);
        hold("r1", "HELD", NOW);

        assertThat(stock("buyer:b0", "buyer:b1", "buyer:b2")).containsExactly("5", "3", "1", "1", "0", "1", "0");
    }

    @SuppressWarnings("unchecked")
    private List<String> stock(String... buyerKeys) {
        List<String> keys = new ArrayList<>(List.of("total", "stock", "committed", "expiry"));
        keys.addAll(List.of(buyerKeys));
        return run("stock.lua", List.class, keys);
    }
}
