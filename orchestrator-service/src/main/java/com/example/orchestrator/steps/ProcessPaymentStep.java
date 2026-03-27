package com.example.orchestrator.steps;

import com.example.orchestrator.client.PaymentServiceClient;
import com.example.orchestrator.compensations.CompensationStep;
import com.example.orchestrator.compensations.RefundPaymentCompensation;
import com.example.orchestrator.orchestrator.OrchestrationContext;
import com.example.orchestrator.orchestrator.OrchestrationStep;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Step 3 of 6: charges the customer for the order total.
 *
 * <p>The order total is computed here by summing {@code unitPrice × quantity} for every
 * item. {@link BigDecimal} arithmetic is used throughout to avoid floating-point rounding
 * errors on currency values.
 *
 * <p><b>Compensation:</b> {@link RefundPaymentCompensation} issues a full refund if a
 * later step fails after payment has been charged.
 *
 * <p><b>Output written to context:</b> {@value PAYMENT_ID_KEY} — the payment gateway
 * reference, required by the compensation to target the correct transaction.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProcessPaymentStep implements OrchestrationStep {

    /**
     * Context key for the payment ID returned by the payment service.
     * Used by {@link RefundPaymentCompensation} to issue the refund.
     */
    public static final String PAYMENT_ID_KEY = "paymentId";

    /** Feign client for the payment service. */
    private final PaymentServiceClient paymentClient;

    /** Injected compensation — returned from {@link #getCompensation()} to roll back this step. */
    private final RefundPaymentCompensation compensation;

    /** {@inheritDoc} */
    @Override
    public String getName() {
        return "ProcessPayment";
    }

    /**
     * Computes the order total and submits a payment request to the payment service.
     * Stores the returned {@code paymentId} in the context for use by
     * {@link RefundPaymentCompensation} if rollback is needed.
     *
     * @param context contains the order request; {@value PAYMENT_ID_KEY} is written on success
     */
    @Override
    public void execute(OrchestrationContext context) {
        log.info("[{}] Processing payment", context.getOrderId());

        // Compute total: sum of (unitPrice × quantity) across all line items.
        // BigDecimal.valueOf converts int quantity to BigDecimal without precision loss.
        BigDecimal total = context.getOrderRequest().getItems().stream()
                .map(item -> item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        log.debug("[{}] Computed order total: {} USD", context.getOrderId(), total);

        var request = new PaymentServiceClient.PaymentRequest(
                context.getOrderId(),
                context.getOrderRequest().getCustomerId(),
                total,
                "USD"  // Currency is hardcoded for this implementation; extend via OrderRequest if needed
        );

        var response = paymentClient.processPayment(request);

        // Store the payment ID so the compensation can target the correct transaction.
        context.setStepResult(PAYMENT_ID_KEY, response.getPaymentId());

        log.info("[{}] Payment processed — paymentId={}, transactionId={}",
                context.getOrderId(), response.getPaymentId(), response.getTransactionId());
    }

    /**
     * Returns the compensation that refunds the charge made by this step.
     *
     * @return {@link RefundPaymentCompensation}, never {@code null}
     */
    @Override
    public CompensationStep getCompensation() {
        return compensation;
    }
}
