package com.example.orchestrator.compensations;

import com.example.orchestrator.orchestrator.OrchestrationContext;

/**
 * Contract for a compensation (rollback) action that undoes the side effects of a
 * corresponding {@link com.example.orchestrator.orchestrator.OrchestrationStep}.
 *
 * <p>Compensation steps are called by {@link com.example.orchestrator.orchestrator.SagaOrchestrator}
 * in <em>reverse</em> order when any forward step fails. For example, if payment succeeds but
 * shipment creation fails, the payment compensation (refund) runs before the inventory
 * compensation (release reservation).
 *
 * <p><b>Idempotency:</b> implementations must be safe to call more than once. The orchestrator
 * makes a best-effort attempt — if a compensation itself throws, the error is logged and the
 * remaining compensations continue running. A re-run or manual retry could therefore call
 * the same compensation again.
 *
 * <p><b>Implementation note:</b> compensation steps are Spring {@code @Component} beans so
 * they can inject the same Feign clients used by their corresponding forward steps.
 */
public interface CompensationStep {

    /**
     * Returns a short, human-readable name for this compensation used in logs.
     * Should describe the undo action (e.g. {@code "ReleaseInventory"}, {@code "RefundPayment"}).
     *
     * @return non-null, non-empty name
     */
    String getName();

    /**
     * Executes the rollback action.
     *
     * <p>Implementations should:
     * <ul>
     *   <li>Read the IDs stored by the corresponding forward step via
     *       {@code context.getStepResultAsString(key)}.</li>
     *   <li>Guard against a missing ID (the forward step may have failed before writing it)
     *       by checking for {@code null} and logging a warning rather than throwing.</li>
     *   <li>Be idempotent — calling this method twice must not cause unintended double-refunds
     *       or double-releases.</li>
     * </ul>
     *
     * @param context the same context used during forward execution; contains step result IDs
     */
    void compensate(OrchestrationContext context);
}
