package com.example.inventory;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Mock inventory service. Returns realistic responses with configurable failure simulation.
 * Set INVENTORY_FAIL_RATE env var (0.0–1.0) to simulate failures for testing.
 */
@Slf4j
@RestController
@RequestMapping("/inventory")
public class InventoryController {

    private static final double FAIL_RATE = Double.parseDouble(
            System.getenv().getOrDefault("INVENTORY_FAIL_RATE", "0.0"));

    /**
     * Checks whether all items in the request are currently in stock.
     *
     * <p>When {@code INVENTORY_FAIL_RATE} is non-zero, a random fraction of calls will return
     * {@code available: false} with a synthetic unavailable product ID to exercise the
     * orchestrator's compensation path without modifying any real state.
     *
     * @param request order ID and the list of items to check
     * @return {@code 200 OK} with a {@link ValidationResponse} indicating availability;
     *         {@code available: false} triggers inventory validation failure in the saga
     */
    @PostMapping("/validate")
    public ResponseEntity<ValidationResponse> validateInventory(@RequestBody ValidationRequest request) {
        log.info("Validating inventory for order {}", request.getOrderId());
        if (Math.random() < FAIL_RATE) {
            log.warn("Simulated inventory validation failure for order {}", request.getOrderId());
            return ResponseEntity.ok(new ValidationResponse(false, List.of("PRODUCT-SIMULATED")));
        }
        return ResponseEntity.ok(new ValidationResponse(true, List.of()));
    }

    /**
     * Places a soft hold on inventory for the specified items.
     *
     * <p>Always succeeds (no failure simulation on reserve). Returns a UUID reservation ID
     * that must be passed to {@link #releaseReservation(String)} if the saga needs to
     * compensate this step.
     *
     * @param request order ID and items to reserve
     * @return {@code 200 OK} with a {@link ReservationResponse} containing the reservation ID
     */
    @PostMapping("/reserve")
    public ResponseEntity<ReservationResponse> reserveInventory(@RequestBody ReservationRequest request) {
        log.info("Reserving inventory for order {}", request.getOrderId());
        String reservationId = UUID.randomUUID().toString();
        return ResponseEntity.ok(new ReservationResponse(reservationId));
    }

    /**
     * Releases a previously placed inventory reservation (compensation action).
     *
     * <p>Called by {@code ReleaseInventoryCompensation} when the saga rolls back after
     * a downstream step failure. Always returns {@code 200 OK}.
     *
     * @param reservationId the reservation ID returned by {@link #reserveInventory}
     * @return {@code 200 OK} once the hold is released
     */
    @DeleteMapping("/reserve/{reservationId}")
    public ResponseEntity<Void> releaseReservation(@PathVariable String reservationId) {
        log.info("Releasing reservation {}", reservationId);
        return ResponseEntity.ok().build();
    }

    // --- DTOs ---

    /** Request body for {@code POST /inventory/validate}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    static class ValidationRequest {
        /** Unique identifier of the order being validated. */
        private String orderId;
        /** List of items (product ID + quantity) to check for availability. */
        private List<Object> items;
    }

    /** Response body for {@code POST /inventory/validate}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    static class ValidationResponse {
        /** {@code true} if all requested items are in stock; {@code false} otherwise. */
        private boolean available;
        /** Product IDs that are out of stock; empty when {@code available} is {@code true}. */
        private List<String> unavailableProductIds;
    }

    /** Request body for {@code POST /inventory/reserve}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    static class ReservationRequest {
        /** Unique identifier of the order placing the reservation. */
        private String orderId;
        /** List of items (product ID + quantity) to reserve. */
        private List<Object> items;
    }

    /** Response body for {@code POST /inventory/reserve}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    static class ReservationResponse {
        /** Opaque identifier for the reservation; used to release the hold via DELETE. */
        private String reservationId;
    }
}
