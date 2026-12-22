package io.github.akbyk.flashsale.platform.web;

import io.github.akbyk.flashsale.platform.web.error.ProblemDetailsHandler;
import io.github.akbyk.flashsale.platform.web.error.ProblemInstanceInterceptor;
import io.github.akbyk.flashsale.platform.web.id.IdGenerator;
import io.github.akbyk.flashsale.platform.web.request.RequestContextFilter;
import io.github.akbyk.flashsale.platform.web.request.SaleIdInterceptor;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.List;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.web.ErrorResponse;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Active in every service that has this module as a dependency; no component scan needed. */
@AutoConfiguration
public class PlatformWebAutoConfiguration {

    /** Tests replace this with a clock they control. */
    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnMissingBean
    IdGenerator idGenerator(Clock clock) {
        return new IdGenerator(clock, new SecureRandom());
    }

    /** Runs first, so log lines from all other filters already carry the request id. */
    @Bean
    FilterRegistrationBean<RequestContextFilter> requestContextFilterRegistration(IdGenerator ids) {
        var registration = new FilterRegistrationBean<>(new RequestContextFilter(ids));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    ProblemDetailsHandler problemDetailsHandler() {
        return new ProblemDetailsHandler();
    }

    @Bean
    WebMvcConfigurer platformWebMvcConfigurer() {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new SaleIdInterceptor());
            }

            @Override
            public void addErrorResponseInterceptors(List<ErrorResponse.Interceptor> interceptors) {
                interceptors.add(new ProblemInstanceInterceptor());
            }
        };
    }
}
