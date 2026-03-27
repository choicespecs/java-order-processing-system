package com.example.shipping;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Mock shipping service. Set SHIPPING_FAIL_RATE env var (0.0–1.0) to simulate failures.
 */
@Slf4j
@RestController
@RequestMapping("/shipments")
public class ShippingController {

    private static final double FAIL_RATE = Double.parseDouble(
            System.getenv().getOrDefault("SHIPPING_FAIL_RATE", "0.0"));

    /**
     * Creates a new shipment for the given order and returns tracking details.
     *
     * <p>When {@code SHIPPING_FAIL_RATE} is non-zero, a random fraction of calls returns
     * {@code 500 INTERNAL_SERVER_ERROR} to simulate a courier API outage, triggering the
     * saga's shipping compensation path. On success, returns a synthetic shipment ID, a
     * tracking number prefixed with {@code TRACK-}, and an estimated delivery date 5 days
     * from now.
     *
     * @param request shipment details including order ID, customer ID, items, and address
     * @return {@code 200 OK} with a {@link ShipmentResponse} on success, or
     *         {@code 500 INTERNAL_SERVER_ERROR} on simulated failure
     */
    @PostMapping
    public ResponseEntity<ShipmentResponse> createShipment(@RequestBody ShipmentRequest request) {
        log.info("Creating shipment for order {}", request.getOrderId());
        if (Math.random() < FAIL_RATE) {
            log.warn("Simulated shipping failure for order {}", request.getOrderId());
            return ResponseEntity.internalServerError().build();
        }
        String shipmentId = UUID.randomUUID().toString();
        String trackingNumber = "TRACK-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase();
        LocalDate estimatedDelivery = LocalDate.now().plusDays(5);
        return ResponseEntity.ok(new ShipmentResponse(shipmentId, trackingNumber, estimatedDelivery));
    }

    /**
     * Cancels a previously created shipment (compensation action).
     *
     * <p>Called by {@code CancelShipmentCompensation} when the saga rolls back. In a real
     * system this must be called before the courier picks up the package; the mock always
     * succeeds regardless of timing. Always returns {@code 200 OK}.
     *
     * @param shipmentId the shipment ID returned by {@link #createShipment}
     * @return {@code 200 OK} once the cancellation is acknowledged
     */
    @DeleteMapping("/{shipmentId}")
    public ResponseEntity<Void> cancelShipment(@PathVariable String shipmentId) {
        log.info("Cancelling shipment {}", shipmentId);
        return ResponseEntity.ok().build();
    }

    // --- DTOs ---

    /** Request body for {@code POST /shipments}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    static class ShipmentRequest {
        /** Unique identifier of the order being shipped. */
        private String orderId;
        /** Identifier of the customer receiving the shipment. */
        private String customerId;
        /** List of items (product ID + quantity) to include in the shipment. */
        private List<Object> items;
        /** Full delivery address as a single string. */
        private String shippingAddress;
    }

    /** Response body for {@code POST /shipments}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    static class ShipmentResponse {
        /** Opaque shipment identifier; used to cancel the shipment via DELETE. */
        private String shipmentId;
        /** Human-readable tracking reference prefixed with {@code TRACK-}. */
        private String trackingNumber;
        /** Estimated delivery date — always 5 calendar days from the shipment creation date. */
        private LocalDate estimatedDelivery;
    }
}
