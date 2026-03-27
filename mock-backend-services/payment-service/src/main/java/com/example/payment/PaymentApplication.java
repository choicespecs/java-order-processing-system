package com.example.payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the mock Payment Service (port 8082).
 *
 * <p>This is a thin Spring Boot stub that simulates a payment processor.
 * It is not a production implementation — it exists solely to make the saga
 * runnable end-to-end in local/CI environments without real payment infrastructure.
 *
 * <p>Failure simulation is controlled via the {@code PAYMENT_FAIL_RATE} environment
 * variable (0.0–1.0). See {@link PaymentController} for endpoint details.
 */
@SpringBootApplication
public class PaymentApplication {

    /**
     * Application entry point. Delegates entirely to Spring Boot's auto-configuration.
     *
     * @param args command-line arguments passed through to {@link SpringApplication#run}
     */
    public static void main(String[] args) {
        SpringApplication.run(PaymentApplication.class, args);
    }
}
