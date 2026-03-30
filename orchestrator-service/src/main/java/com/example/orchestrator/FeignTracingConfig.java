package com.example.orchestrator;

import feign.micrometer.MicrometerObservationCapability;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.context.annotation.Bean;

/**
 * Feign default configuration that explicitly wires Micrometer tracing into every Feign client.
 *
 * <p>Spring Cloud OpenFeign's auto-configuration creates {@link MicrometerObservationCapability}
 * via {@code FeignAutoConfiguration} using {@code @ConditionalOnBean(ObservationRegistry.class)}.
 * If {@code FeignAutoConfiguration} is processed before {@code ObservationAutoConfiguration}
 * registers the {@link ObservationRegistry}, that condition silently fails and no capability
 * is added — Feign calls execute without creating child spans.
 *
 * <p>Registering the capability here as a Feign {@code defaultConfiguration} bypasses that
 * ordering issue: the bean is placed directly inside each Feign client's child context where
 * {@code FeignClientFactoryBean.configureUsingConfiguration} will always find it.
 *
 * <p>This class intentionally has no {@code @Configuration} annotation so that component
 * scanning does not pick it up as a regular Spring bean — it is only activated via
 * {@code @EnableFeignClients(defaultConfiguration = FeignTracingConfig.class)}.
 */
public class FeignTracingConfig {

    @Bean
    public MicrometerObservationCapability micrometerObservationCapability(ObservationRegistry registry) {
        return new MicrometerObservationCapability(registry);
    }
}
