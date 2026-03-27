package com.example.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the mock Notification Service (port 8084).
 *
 * <p>This is a thin Spring Boot stub that simulates an email/SMS gateway.
 * It is not a production implementation — notifications are logged to stdout only.
 * The service always returns {@code 200 OK}; there is intentionally no failure rate
 * because the orchestrator treats notification as a best-effort, non-compensatable step.
 *
 * <p>See {@link NotificationController} for endpoint details.
 */
@SpringBootApplication
public class NotificationApplication {

    /**
     * Application entry point. Delegates entirely to Spring Boot's auto-configuration.
     *
     * @param args command-line arguments passed through to {@link SpringApplication#run}
     */
    public static void main(String[] args) {
        SpringApplication.run(NotificationApplication.class, args);
    }
}
