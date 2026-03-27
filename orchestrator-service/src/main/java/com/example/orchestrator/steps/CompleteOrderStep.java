package com.example.orchestrator.steps;

import com.example.orchestrator.compensations.CompensationStep;
import com.example.orchestrator.model.OrderStatus;
import com.example.orchestrator.orchestrator.OrchestrationContext;
import com.example.orchestrator.orchestrator.OrchestrationStep;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Step 6 of 6: marks the order as successfully completed.
 *
 * <p>This is the final step in the saga. Its sole responsibility is to set
 * {@link OrchestrationContext#setCurrentStatus} to {@link OrderStatus#COMPLETED},
 * which {@link com.example.orchestrator.orchestrator.OrderOrchestrator} then persists to
 * the database.
 *
 * <p>No external service calls are made here — the step is a logical "seal" on the saga
 * that makes the completion status explicit rather than inferring it from the absence of
 * exceptions.
 *
 * <p><b>No compensation:</b> once all previous steps have succeeded there is nothing to
 * undo for completion itself, so {@link #getCompensation()} returns {@code null}.
 */
@Slf4j
@Component
public class CompleteOrderStep implements OrchestrationStep {

    /** {@inheritDoc} */
    @Override
    public String getName() {
        return "CompleteOrder";
    }

    /**
     * Sets the order status to {@link OrderStatus#COMPLETED} in the context.
     * {@link com.example.orchestrator.orchestrator.OrderOrchestrator} will persist this
     * status to the database after {@code executeSaga} returns.
     *
     * @param context the shared saga context; {@code currentStatus} is updated to COMPLETED
     */
    @Override
    public void execute(OrchestrationContext context) {
        // Explicitly set COMPLETED so OrderOrchestrator does not need to infer success
        // from the absence of an exception.
        context.setCurrentStatus(OrderStatus.COMPLETED);
        log.info("[{}] Order completed successfully — all saga steps passed",
                context.getOrderId());
    }

    /**
     * Returns {@code null} — there are no side effects to undo for the completion marker.
     */
    @Override
    public CompensationStep getCompensation() {
        return null;
    }
}
