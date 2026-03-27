package com.example.inventory;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the mock Inventory Service (port 8081).
 *
 * <p>This is a thin Spring Boot stub that simulates a warehouse inventory system.
 * It is not a production implementation — it exists solely to make the saga
 * runnable end-to-end in local/CI environments without real inventory infrastructure.
 *
 * <p>Failure simulation is controlled via the {@code INVENTORY_FAIL_RATE} environment
 * variable (0.0–1.0). See {@link InventoryController} for endpoint details.
 */
@SpringBootApplication
public class InventoryApplication {

    /**
     * Application entry point. Delegates entirely to Spring Boot's auto-configuration.
     *
     * @param args command-line arguments passed through to {@link SpringApplication#run}
     */
    public static void main(String[] args) {
        SpringApplication.run(InventoryApplication.class, args);
    }
}
