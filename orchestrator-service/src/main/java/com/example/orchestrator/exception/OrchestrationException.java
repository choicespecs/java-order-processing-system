package com.example.orchestrator.exception;

/**
 * Thrown when a saga step fails in a way that should trigger compensation.
 *
 * <p>Carries two pieces of structured context beyond the plain message:
 * <ul>
 *   <li>{@link #orderId} — lets log aggregators correlate the error with the affected order.</li>
 *   <li>{@link #stepName} — identifies which step failed so the error response can tell
 *       the caller exactly where in the workflow the problem occurred.</li>
 * </ul>
 *
 * <p>This is an unchecked exception ({@code RuntimeException}) so steps do not need to
 * declare it in their method signatures. {@code SagaOrchestrator} catches it, triggers
 * compensation, then re-throws so the exception propagates back to {@code OrderController}.
 */
public class OrchestrationException extends RuntimeException {

    /** The order ID being processed when the failure occurred. Used for structured logging. */
    private final String orderId;

    /**
     * The {@link com.example.orchestrator.orchestrator.OrchestrationStep#getName()} value
     * of the step that failed (e.g. "ProcessPayment").
     */
    private final String stepName;

    /**
     * Constructs an exception without a root cause.
     * Use when the step itself detected a business-logic failure (e.g. inventory unavailable)
     * rather than an infrastructure exception.
     *
     * @param message  human-readable description of the failure
     * @param orderId  the order being processed
     * @param stepName the step that failed
     */
    public OrchestrationException(String message, String orderId, String stepName) {
        super(message);
        this.orderId = orderId;
        this.stepName = stepName;
    }

    /**
     * Constructs an exception wrapping an underlying cause.
     * Use when a downstream Feign call or infrastructure error triggered the failure.
     *
     * @param message  human-readable description of the failure
     * @param orderId  the order being processed
     * @param stepName the step that failed
     * @param cause    the original exception
     */
    public OrchestrationException(String message, String orderId, String stepName, Throwable cause) {
        super(message, cause);
        this.orderId = orderId;
        this.stepName = stepName;
    }

    /** Returns the order ID that was being processed when the exception was thrown. */
    public String getOrderId() {
        return orderId;
    }

    /** Returns the name of the saga step that threw this exception. */
    public String getStepName() {
        return stepName;
    }
}
