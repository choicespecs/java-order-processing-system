package com.example.orchestrator.orchestrator;

import com.example.orchestrator.compensations.CompensationStep;
import com.example.orchestrator.model.OrderStatus;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.ListIterator;

/**
 * Generic saga execution engine that knows nothing about orders specifically.
 *
 * <p><b>Responsibility:</b> given an ordered list of {@link OrchestrationStep}s and a
 * shared {@link OrchestrationContext}, this class:
 * <ol>
 *   <li>Executes each step in sequence.</li>
 *   <li>On any failure, triggers compensations for already-completed steps in
 *       <em>reverse</em> order (LIFO) to undo their side effects.</li>
 *   <li>Re-throws the original exception so the caller (OrderOrchestrator) can persist
 *       the failure status.</li>
 * </ol>
 *
 * <p><b>Separation of concerns:</b> this class is intentionally order-agnostic. All
 * order-specific wiring (which steps run, in what order, against which services) lives
 * in {@link OrderOrchestrator}.
 *
 * <p><b>Compensation strategy:</b> best-effort. If a compensation step itself throws,
 * the error is logged and execution continues with the next compensation. This prevents
 * a single failing compensation from blocking all others. Failures that cannot be
 * automatically compensated require manual intervention.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SagaOrchestrator {

    private final ObservationRegistry observationRegistry;

    /**
     * Execute all {@code steps} in order against the shared {@code context}.
     *
     * <p>If a step throws any exception:
     * <ol>
     *   <li>The context status is set to {@link OrderStatus#COMPENSATING}.</li>
     *   <li>The failure reason is captured from the exception message.</li>
     *   <li>{@link #compensate} runs on all steps that have already completed.</li>
     *   <li>The original exception is re-thrown.</li>
     * </ol>
     *
     * @param steps   ordered list of steps to execute; must not be modified during execution
     * @param context fresh context pre-populated with order data
     * @throws RuntimeException the original exception from the failing step, after compensation
     */
    public void executeSaga(List<OrchestrationStep> steps, OrchestrationContext context) {
        // Track completed steps locally so we know which ones to compensate if a later step fails.
        // We use a separate list (not context.getCompletedStepNames()) because compensation
        // needs the step objects themselves (not just names) to call getCompensation().
        List<OrchestrationStep> completed = new ArrayList<>();

        for (OrchestrationStep step : steps) {
            log.info("[{}] Starting step: {}", context.getOrderId(), step.getName());

            // Each step gets its own child span in Zipkin. openScope() makes this observation
            // the "current" one on the thread so that Feign calls made inside the step
            // inherit it as their parent span.
            Observation obs = Observation.createNotStarted(step.getName(), observationRegistry)
                    .lowCardinalityKeyValue("order.id", context.getOrderId())
                    .start();
            try {
                try (Observation.Scope ignored = obs.openScope()) {
                    step.execute(context);
                }

                // Record the step as completed only after execute() returns without throwing.
                completed.add(step);
                context.getCompletedStepNames().add(step.getName());
                obs.stop();

                log.info("[{}] Completed step: {}", context.getOrderId(), step.getName());
            } catch (Exception e) {
                log.error("[{}] Step '{}' failed: {}", context.getOrderId(), step.getName(), e.getMessage());
                obs.error(e);
                obs.stop();

                // Mark the saga as rolling back before running compensations so that
                // any observer (e.g. a status poll) sees COMPENSATING rather than a stale status.
                context.setCurrentStatus(OrderStatus.COMPENSATING);
                context.setFailureReason(e.getMessage());

                // Run compensations for already-completed steps in reverse order.
                compensate(completed, context);

                // Re-throw so OrderOrchestrator can persist the final FAILED/COMPENSATED status.
                throw e;
            }
        }
    }

    /**
     * Runs the compensation for each step in {@code completedSteps} in reverse (LIFO) order.
     *
     * <p>Reverse order matters: the last step to complete must be the first to compensate.
     * For example, if payment succeeds and then shipment fails, the shipment compensation
     * would run before the payment refund — except that CreateShipment failed before producing
     * a shipmentId, so its compensation is a no-op; the payment refund runs next.
     *
     * <p>Each compensation is wrapped in its own try-catch so one failure does not
     * prevent the others from running.
     *
     * @param completedSteps steps whose {@code execute()} succeeded and may need rolling back
     * @param context        the shared context containing step result IDs needed for compensation
     */
    private void compensate(List<OrchestrationStep> completedSteps, OrchestrationContext context) {
        log.info("[{}] Starting compensation for {} completed step(s)",
                context.getOrderId(), completedSteps.size());

        // ListIterator starting from the end gives us reverse-order traversal without copying.
        ListIterator<OrchestrationStep> it = completedSteps.listIterator(completedSteps.size());

        while (it.hasPrevious()) {
            OrchestrationStep step = it.previous();
            CompensationStep compensation = step.getCompensation();

            // Steps with no side effects (e.g. validation, notification) return null here.
            if (compensation == null) {
                log.debug("[{}] Step '{}' has no compensation — skipping",
                        context.getOrderId(), step.getName());
                continue;
            }

            log.info("[{}] Running compensation: {}", context.getOrderId(), compensation.getName());
            try {
                compensation.compensate(context);
            } catch (Exception e) {
                // Best-effortc: log the failure but ontinue compensating remaining steps.
                // These failures typically require manual investigation (e.g. refund stuck in gateway).
                log.error("[{}] Compensation '{}' failed: {}",
                        context.getOrderId(), compensation.getName(), e.getMessage(), e);
            }
        }

        // All compensations attempted; mark as COMPENSATED regardless of individual failures.
        context.setCurrentStatus(OrderStatus.COMPENSATED);
        log.info("[{}] Compensation pass complete — final status: COMPENSATED", context.getOrderId());
    }
}
