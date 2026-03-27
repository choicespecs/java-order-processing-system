package com.example.orchestrator.steps;

import com.example.orchestrator.client.NotificationServiceClient;
import com.example.orchestrator.compensations.CompensationStep;
import com.example.orchestrator.orchestrator.OrchestrationContext;
import com.example.orchestrator.orchestrator.OrchestrationStep;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Step 5 of 6: sends an order-confirmation notification to the customer.
 *
 * <p>The message includes the order ID and the tracking number written to the context
 * by {@link CreateShipmentStep} so the customer can monitor their delivery.
 *
 * <p><b>No compensation:</b> notifications are fire-and-forget — if the order is being
 * rolled back we do not send a "un-notification". Returning {@code null} from
 * {@link #getCompensation()} signals this to {@link com.example.orchestrator.orchestrator.SagaOrchestrator}.
 *
 * <p><b>Failure behaviour:</b> if the notification service is unavailable this step will
 * throw and trigger compensation of the preceding steps (refund + release inventory).
 * In a production system you might want to make this step non-critical — e.g. publish
 * to a queue and mark the order COMPLETED regardless, letting the notification retry
 * asynchronously. That enhancement is tracked in Phase 4.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SendNotificationStep implements OrchestrationStep {

    /** Feign client for the notification service. */
    private final NotificationServiceClient notificationClient;

    /** {@inheritDoc} */
    @Override
    public String getName() {
        return "SendNotification";
    }

    /**
     * Builds a confirmation message containing the order ID and tracking number,
     * then dispatches it via the notification service.
     *
     * <p>The tracking number is read from the context key written by {@link CreateShipmentStep}.
     * If the key is missing (should not happen in a healthy flow) the message will contain
     * {@code "null"} for the tracking number rather than throwing.
     *
     * @param context must contain {@link CreateShipmentStep#TRACKING_NUMBER_KEY}
     */
    @Override
    public void execute(OrchestrationContext context) {
        log.info("[{}] Sending order confirmation notification to customer {}",
                context.getOrderId(), context.getOrderRequest().getCustomerId());

        // Read the tracking number produced by the previous step.
        String trackingNumber = context.getStepResultAsString(CreateShipmentStep.TRACKING_NUMBER_KEY);

        // Build a human-readable confirmation message.
        String message = String.format(
                "Your order %s has been confirmed. Tracking number: %s",
                context.getOrderId(), trackingNumber
        );

        var request = new NotificationServiceClient.NotificationRequest(
                context.getOrderRequest().getCustomerId(),
                context.getOrderId(),
                "ORDER_CONFIRMED",  // Notification type — used by the notification service to select template
                message
        );

        notificationClient.sendNotification(request);

        log.info("[{}] Notification dispatched to customer {}",
                context.getOrderId(), context.getOrderRequest().getCustomerId());
    }

    /**
     * Returns {@code null} — notifications are fire-and-forget with no compensation.
     * We do not "un-notify" a customer when an order is rolled back.
     */
    @Override
    public CompensationStep getCompensation() {
        return null;
    }
}
