package com.example.orchestrator.compensations;

import com.example.orchestrator.client.PaymentServiceClient;
import com.example.orchestrator.orchestrator.OrchestrationContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Compensation for {@link com.example.orchestrator.steps.ProcessPaymentStep}.
 *
 * <p>Calls the payment service to refund the charge that was applied during the forward step.
 *
 * <p><b>When this runs:</b> any time a step <em>after</em> ProcessPaymentStep fails —
 * i.e. CreateShipmentStep or SendNotificationStep throws an exception. Runs before
 * {@link ReleaseInventoryCompensation} in the compensation order (LIFO).
 *
 * <p><b>Financial safety:</b> a failed refund is logged but does not block other compensations.
 * Operations teams should monitor for {@code "Compensation 'RefundPayment' failed"} log entries
 * which indicate a payment that needs manual refund processing.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundPaymentCompensation implements CompensationStep {

    /**
     * Context key under which {@link com.example.orchestrator.steps.ProcessPaymentStep}
     * stored the payment ID.  Must match {@code ProcessPaymentStep.PAYMENT_ID_KEY}.
     */
    static final String PAYMENT_ID_KEY = "paymentId";

    /** Feign client used to call the payment service's refund endpoint. */
    private final PaymentServiceClient paymentClient;

    /** {@inheritDoc} */
    @Override
    public String getName() {
        return "RefundPayment";
    }

    /**
     * Issues a refund for the payment stored in the context.
     *
     * <p>Skips with a warning if no {@code paymentId} is found — this means
     * ProcessPaymentStep failed before the payment was actually charged.
     *
     * @param context the saga context; must contain {@code "paymentId"} if payment succeeded
     */
    @Override
    public void compensate(OrchestrationContext context) {
        // Guard: payment ID may be absent if ProcessPaymentStep failed before writing it.
        String paymentId = context.getStepResultAsString(PAYMENT_ID_KEY);
        if (paymentId == null) {
            log.warn("[{}] No paymentId in context — skipping payment refund",
                    context.getOrderId());
            return;
        }

        log.info("[{}] Refunding payment {}", context.getOrderId(), paymentId);
        paymentClient.refundPayment(paymentId);
        log.info("[{}] Payment {} refunded successfully", context.getOrderId(), paymentId);
    }
}
