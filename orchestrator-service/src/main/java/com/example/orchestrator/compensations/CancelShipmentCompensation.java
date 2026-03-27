package com.example.orchestrator.compensations;

import com.example.orchestrator.client.ShippingServiceClient;
import com.example.orchestrator.orchestrator.OrchestrationContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Compensation for {@link com.example.orchestrator.steps.CreateShipmentStep}.
 *
 * <p>Calls the shipping service to cancel the booking made during the forward step,
 * preventing a courier from picking up goods that will not be shipped.
 *
 * <p><b>When this runs:</b> any time a step after CreateShipmentStep fails — in practice
 * only SendNotificationStep, since CompleteOrderStep has no external calls.
 * Also runs if CreateShipmentStep itself succeeds but a retry scenario re-triggers compensation.
 *
 * <p><b>Timing sensitivity:</b> in a real system the courier may have already picked up
 * the parcel by the time this compensation runs. The shipping service should handle
 * late-cancellation business rules (e.g. return-to-sender). That logic is outside
 * the orchestrator's scope.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CancelShipmentCompensation implements CompensationStep {

    /**
     * Context key under which {@link com.example.orchestrator.steps.CreateShipmentStep}
     * stored the shipment ID.  Must match {@code CreateShipmentStep.SHIPMENT_ID_KEY}.
     */
    static final String SHIPMENT_ID_KEY = "shipmentId";

    /** Feign client used to call the shipping service's cancel endpoint. */
    private final ShippingServiceClient shippingClient;

    /** {@inheritDoc} */
    @Override
    public String getName() {
        return "CancelShipment";
    }

    /**
     * Cancels the shipment whose ID is stored in the context.
     *
     * <p>Skips with a warning if no {@code shipmentId} is found — this means
     * CreateShipmentStep failed before the booking was confirmed.
     *
     * @param context the saga context; must contain {@code "shipmentId"} if shipment was booked
     */
    @Override
    public void compensate(OrchestrationContext context) {
        // Guard: shipment ID may be absent if CreateShipmentStep failed before writing it.
        String shipmentId = context.getStepResultAsString(SHIPMENT_ID_KEY);
        if (shipmentId == null) {
            log.warn("[{}] No shipmentId in context — skipping shipment cancellation",
                    context.getOrderId());
            return;
        }

        log.info("[{}] Cancelling shipment {}", context.getOrderId(), shipmentId);
        shippingClient.cancelShipment(shipmentId);
        log.info("[{}] Shipment {} cancelled successfully", context.getOrderId(), shipmentId);
    }
}
