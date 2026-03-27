package com.example.orchestrator.client;

import com.example.orchestrator.model.OrderItem;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Feign client for the inventory service.
 *
 * <p>The {@code url} property is resolved from {@code services.inventory.url} in
 * {@code application.yml}, defaulting to {@code http://localhost:8081}. In Docker Compose
 * this is overridden to {@code http://inventory-service:8081} via an environment variable.
 *
 * <p>DTOs are declared as inner static classes so this file is self-contained — the
 * orchestrator has no dependency on the inventory service's own model classes.
 *
 * <p>Feign translates method calls into HTTP requests; any non-2xx response causes a
 * {@code FeignException} which propagates as a saga step failure and triggers compensation.
 */
@FeignClient(name = "inventory-service", url = "${services.inventory.url}")
public interface InventoryServiceClient {

    /**
     * Checks whether all requested products are currently available in sufficient quantity.
     *
     * @param request the order ID and list of items to validate
     * @return a response indicating availability and any unavailable product IDs
     */
    @PostMapping("/inventory/validate")
    ValidationResponse validateInventory(@RequestBody ValidationRequest request);

    /**
     * Reserves the requested items, preventing them from being allocated to other orders.
     *
     * @param request the order ID and list of items to reserve
     * @return a response containing the reservation ID needed for later release or fulfilment
     */
    @PostMapping("/inventory/reserve")
    ReservationResponse reserveInventory(@RequestBody ReservationRequest request);

    /**
     * Releases a previously created reservation, returning the stock to the available pool.
     * Called by {@link com.example.orchestrator.compensations.ReleaseInventoryCompensation}.
     *
     * @param reservationId the ID returned by {@link #reserveInventory}
     */
    @DeleteMapping("/inventory/reserve/{reservationId}")
    void releaseReservation(@PathVariable("reservationId") String reservationId);

    // -------------------------------------------------------------------------
    // DTOs — inner static classes keep the contract co-located with the client
    // -------------------------------------------------------------------------

    /** Request body for {@link #validateInventory}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    class ValidationRequest {
        /** Order ID used for logging and tracing on the inventory service side. */
        private String orderId;
        /** Items to check; the inventory service verifies each productId has sufficient stock. */
        private List<OrderItem> items;
    }

    /** Response from {@link #validateInventory}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    class ValidationResponse {
        /** {@code true} if all items are available; {@code false} if any product is out of stock. */
        private boolean available;
        /** Product IDs that could not be fulfilled; empty when {@link #available} is {@code true}. */
        private List<String> unavailableProductIds;
    }

    /** Request body for {@link #reserveInventory}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    class ReservationRequest {
        /** Order ID that owns this reservation; used to correlate reservations with orders. */
        private String orderId;
        /** Items to reserve; must match the items validated in the preceding step. */
        private List<OrderItem> items;
    }

    /** Response from {@link #reserveInventory}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    class ReservationResponse {
        /**
         * Unique identifier for this reservation.
         * Stored in the saga context under {@code "reservationId"} and passed to
         * {@link #releaseReservation} if compensation is needed.
         */
        private String reservationId;
    }
}
