package com.example.orchestrator.client;

import com.example.orchestrator.model.OrderItem;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * Feign client for the shipping service.
 *
 * <p>URL is resolved from {@code services.shipping.url} (default {@code http://localhost:8083}).
 * Override via {@code SHIPPING_SERVICE_URL} environment variable in Docker Compose.
 *
 * <p>A shipment booking is the most time-sensitive compensation: if a courier has already
 * collected the parcel, cancelling the shipment requires the courier to return it.
 * The shipping service is responsible for handling that business logic.
 */
@FeignClient(name = "shipping-service", url = "${services.shipping.url}")
public interface ShippingServiceClient {

    /**
     * Books a shipment with the courier for the given order.
     *
     * @param request delivery details including items and destination address
     * @return shipment confirmation with a booking ID and customer-facing tracking number
     */
    @PostMapping("/shipments")
    ShipmentResponse createShipment(@RequestBody ShipmentRequest request);

    /**
     * Cancels a previously booked shipment.
     * Called by {@link com.example.orchestrator.compensations.CancelShipmentCompensation}.
     *
     * @param shipmentId the ID returned by {@link #createShipment}
     */
    @DeleteMapping("/shipments/{shipmentId}")
    void cancelShipment(@PathVariable("shipmentId") String shipmentId);

    // -------------------------------------------------------------------------
    // DTOs
    // -------------------------------------------------------------------------

    /** Request body for {@link #createShipment}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    class ShipmentRequest {
        /** Used to correlate the shipment record with the order on the shipping service side. */
        private String orderId;
        /** Identifies the customer for courier labelling and potential customer service queries. */
        private String customerId;
        /** Items being shipped; used by the courier to generate packing and manifests. */
        private List<OrderItem> items;
        /** Full postal address the courier will deliver to. */
        private String shippingAddress;
    }

    /** Response from {@link #createShipment}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    class ShipmentResponse {
        /**
         * Internal shipment booking reference.
         * Stored in the saga context under {@code "shipmentId"} and passed to
         * {@link #cancelShipment} if compensation is triggered.
         */
        private String shipmentId;
        /**
         * Customer-facing parcel tracking code (e.g. "TRACK-A1B2C3D4E5").
         * Stored in the context under {@code "trackingNumber"} and included in the
         * confirmation notification sent to the customer.
         */
        private String trackingNumber;
        /** Estimated date the parcel will be delivered; included for informational purposes. */
        private LocalDate estimatedDelivery;
    }
}
