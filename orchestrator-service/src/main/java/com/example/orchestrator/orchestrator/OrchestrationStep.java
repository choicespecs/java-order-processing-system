package com.example.orchestrator.orchestrator;

import com.example.orchestrator.compensations.CompensationStep;

/**
 * Contract for a single forward step in the order saga.
 *
 * <p>Each implementation represents one discrete unit of work (e.g. reserve inventory,
 * charge payment). Steps are stateless Spring {@code @Component} beans — they must not
 * store any per-request state on their fields. All shared state travels through
 * {@link OrchestrationContext} which is created fresh for every order.
 *
 * <p><b>Execution model:</b> {@link com.example.orchestrator.orchestrator.SagaOrchestrator}
 * calls {@link #execute} on each step in sequence. If any step throws, the orchestrator
 * stops the forward pass and calls {@link CompensationStep#compensate} on already-completed
 * steps in reverse order.
 *
 * <p><b>Adding a new step:</b>
 * <ol>
 *   <li>Create a class in {@code steps/} implementing this interface.</li>
 *   <li>If the step has side effects that must be rolled back, implement a corresponding
 *       {@link CompensationStep} in {@code compensations/} and return it from
 *       {@link #getCompensation()}. Return {@code null} if no rollback is needed.</li>
 *   <li>Inject the new step into
 *       {@link com.example.orchestrator.orchestrator.OrderOrchestrator} and add it to
 *       the ordered {@code steps} list.</li>
 * </ol>
 */
public interface OrchestrationStep {

    /**
     * Returns a short, human-readable name for this step used in logs and state tracking.
     * Should be consistent with the class name (e.g. {@code "ReserveInventory"}).
     *
     * @return non-null, non-empty step name
     */
    String getName();

    /**
     * Executes the step's business logic against the given context.
     *
     * <p>Implementations should:
     * <ul>
     *   <li>Read inputs from {@code context.getOrderRequest()} and previous step results
     *       via {@code context.getStepResult(key)}.</li>
     *   <li>Store any outputs needed by later steps or compensations via
     *       {@code context.setStepResult(key, value)}.</li>
     *   <li>Throw {@link com.example.orchestrator.exception.OrchestrationException}
     *       (or let any runtime exception propagate) to signal failure and trigger compensation.</li>
     * </ul>
     *
     * @param context mutable bag of state shared across all steps in this saga run
     * @throws com.example.orchestrator.exception.OrchestrationException on business-logic failure
     * @throws RuntimeException on infrastructure failure (Feign timeout, etc.)
     */
    void execute(OrchestrationContext context);

    /**
     * Returns the compensation to undo this step's side effects, or {@code null} if no
     * rollback is needed (e.g. read-only validation steps or fire-and-forget notifications).
     *
     * <p>Called by {@link com.example.orchestrator.orchestrator.SagaOrchestrator} only
     * <em>after</em> {@link #execute} has succeeded, so the compensation can safely
     * assume that any IDs written to the context during execution are available.
     *
     * @return a {@link CompensationStep} instance, or {@code null}
     */
    CompensationStep getCompensation();
}
