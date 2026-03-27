package com.example.orchestrator.steps;

import com.example.orchestrator.client.ShippingServiceClient;
import com.example.orchestrator.compensations.CancelShipmentCompensation;
import com.example.orchestrator.compensations.CompensationStep;
import com.example.orchestrator.orchestrator.OrchestrationContext;
import com.example.orchestrator.orchestrator.OrchestrationStep;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Step 4 of 6: books a shipment with the courier service.
 *
 * <p>On success the shipping service returns a {@code shipmentId} (internal booking reference)
 * and a {@code trackingNumber} (customer-facing parcel tracking code). Both are written to
 * the context so the notification step can include the tracking number in the confirmation
 * message.
 *
 * <p><b>Compensation:</b> {@link CancelShipmentCompensation} cancels the booking if a later
 * step fails (in practice only SendNotificationStep could fail after this point).
 *
 * <p><b>Outputs written to context:</b>
 * <ul>
 *   <li>{@value SHIPMENT_ID_KEY}    — internal booking reference used by compensation</li>
 *   <li>{@value TRACKING_NUMBER_KEY} — surfaced in the confirmation notification</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CreateShipmentStep implements OrchestrationStep {

    /**
     * Context key for the shipment ID (internal courier booking reference).
     * Used by {@link CancelShipmentCompensation} to cancel the booking.
     */
    public static final String SHIPMENT_ID_KEY = "shipmentId";

    /**
     * Context key for the customer-facing parcel tracking number.
     * Read by {@link SendNotificationStep} to include in the confirmation message.
     */
    public static final String TRACKING_NUMBER_KEY = "trackingNumber";

    /** Feign client for the shipping service. */
    private final ShippingServiceClient shippingClient;

    /** Injected compensation — returned from {@link #getCompensation()} to roll back this step. */
    private final CancelShipmentCompensation compensation;

    /** {@inheritDoc} */
    @Override
    public String getName() {
        return "CreateShipment";
    }

    /**
     * Submits a shipment booking request to the shipping service.
     * Writes {@value SHIPMENT_ID_KEY} and {@value TRACKING_NUMBER_KEY} to the context.
     *
     * @param context contains order request with item list and shipping address
     */
    @Override
    public void execute(OrchestrationContext context) {
        log.info("[{}] Creating shipment to: {}",
                context.getOrderId(), context.getOrderRequest().getShippingAddress());

        var request = new ShippingServiceClient.ShipmentRequest(
                context.getOrderId(),
                context.getOrderRequest().getCustomerId(),
                context.getOrderRequest().getItems(),
                context.getOrderRequest().getShippingAddress()
        );

        var response = shippingClient.createShipment(request);

        // Store both IDs: shipmentId for compensation, trackingNumber for the notification.
        context.setStepResult(SHIPMENT_ID_KEY, response.getShipmentId());
        context.setStepResult(TRACKING_NUMBER_KEY, response.getTrackingNumber());

        log.info("[{}] Shipment created — shipmentId={}, trackingNumber={}, estimatedDelivery={}",
                context.getOrderId(), response.getShipmentId(),
                response.getTrackingNumber(), response.getEstimatedDelivery());
    }

    /**
     * Returns the compensation that cancels the shipment booking created by this step.
     *
     * @return {@link CancelShipmentCompensation}, never {@code null}
     */
    @Override
    public CompensationStep getCompensation() {
        return compensation;
    }
}
