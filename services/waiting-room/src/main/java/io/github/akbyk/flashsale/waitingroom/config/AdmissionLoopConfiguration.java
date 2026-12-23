package io.github.akbyk.flashsale.waitingroom.config;

import io.github.akbyk.flashsale.waitingroom.application.AdmitBuyersService;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class AdmissionLoopConfiguration {

    /** Fixed delay: the next round starts after the last one has finished, so rounds never overlap. */
    @Bean
    SchedulingConfigurer admissionLoop(AdmitBuyersService admitBuyers, WaitingRoomProperties properties) {
        Duration interval = properties.admissionInterval();
        return tasks -> tasks.addFixedDelayTask(new FixedDelayTask(admitBuyers::admitBuyers, interval, interval));
    }
}
