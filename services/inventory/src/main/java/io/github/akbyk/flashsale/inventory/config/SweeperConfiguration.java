package io.github.akbyk.flashsale.inventory.config;

import io.github.akbyk.flashsale.inventory.application.ExpireHoldsService;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SweeperConfiguration {

    /** Fixed delay: the next round starts after the last one has finished, so rounds never overlap. */
    @Bean
    SchedulingConfigurer expirySweeper(ExpireHoldsService expireHolds, InventoryProperties properties) {
        Duration interval = properties.sweepInterval();
        return tasks -> tasks.addFixedDelayTask(new FixedDelayTask(expireHolds::releaseExpired, interval, interval));
    }
}
