package com.example.shipping;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the mock Shipping Service (port 8083).
 *
 * <p>This is a thin Spring Boot stub that simulates a fulfilment/courier system.
 * It is not a production implementation — it exists solely to make the saga
 * runnable end-to-end in local/CI environments without real shipping infrastructure.
 *
 * <p>Failure simulation is controlled via the {@code SHIPPING_FAIL_RATE} environment
 * variable (0.0–1.0). See {@link ShippingController} for endpoint details.
 */
@SpringBootApplication
public class ShippingApplication {

    /**
     * Application entry point. Delegates entirely to Spring Boot's auto-configuration.
     *
     * @param args command-line arguments passed through to {@link SpringApplication#run}
     */
    public static void main(String[] args) {
        SpringApplication.run(ShippingApplication.class, args);
    }
}
