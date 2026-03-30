package com.example.orchestrator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * Entry point for the Order Orchestrator Service.
 *
 * <p>Bootstraps the Spring Boot application and enables Feign client discovery so that
 * interfaces annotated with {@code @FeignClient} are automatically proxied and registered
 * as Spring beans (see {@code client} package).
 *
 * <p>All infrastructure (PostgreSQL, Redis, Zipkin) and backend service URLs are resolved
 * from environment variables at startup — refer to {@code application.yml} for defaults.
 */
@SpringBootApplication
@EnableFeignClients(defaultConfiguration = FeignTracingConfig.class)
public class OrchestratorApplication {

    /**
     * Application entry point. Delegates entirely to Spring Boot's auto-configuration.
     *
     * @param args command-line arguments passed through to {@link SpringApplication#run}
     */
    public static void main(String[] args) {
        SpringApplication.run(OrchestratorApplication.class, args);
    }
}
