package com.example.orchestrator.orchestrator;

import com.example.orchestrator.model.OrderRequest;
import com.example.orchestrator.model.OrderStatus;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Mutable bag-of-state that is created once per order and threaded through every step
 * in the saga.
 *
 * <p><b>Why a shared context instead of method parameters?</b>
 * Each step in the saga may produce outputs that later steps need (e.g.
 * {@code reservationId} produced by ReserveInventory is consumed by
 * ReleaseInventoryCompensation). Passing these as method arguments would require every
 * step signature to know about every possible output — the context map decouples steps
 * from each other.
 *
 * <p><b>Thread safety:</b> a fresh instance is created for every {@code processOrder()} call
 * so no locking is needed. Do not share instances across requests.
 *
 * <p>Lombok {@code @Getter} / {@code @Setter} generates accessors for all fields.
 * The two collection fields are initialised inline so callers never see {@code null}.
 */
@Getter
@Setter
public class OrchestrationContext {

    /** Unique identifier of the order being processed (UUID string). */
    private String orderId;

    /**
     * Caller-supplied idempotency key copied from the request.
     * Stored here so compensation steps and the orchestrator can reference it
     * without needing the full request object.
     */
    private String idempotencyKey;

    /** The original order request containing customer ID, items, and shipping address. */
    private OrderRequest orderRequest;

    /**
     * The last status set by any step or by the saga engine.
     * Updated by {@code CompleteOrderStep} to {@code COMPLETED} on success, or by
     * {@code SagaOrchestrator} to {@code COMPENSATING} / {@code COMPENSATED} on failure.
     */
    private OrderStatus currentStatus;

    /**
     * Human-readable reason the saga failed.
     * Set by {@code SagaOrchestrator} from the failing step's exception message.
     * {@code null} on the happy path.
     */
    private String failureReason;

    /**
     * Keyed results produced by individual steps.
     *
     * <p>Examples of keys written during a successful run:
     * <ul>
     *   <li>{@code "reservationId"} — written by ReserveInventoryStep</li>
     *   <li>{@code "paymentId"}     — written by ProcessPaymentStep</li>
     *   <li>{@code "shipmentId"}    — written by CreateShipmentStep</li>
     *   <li>{@code "trackingNumber"} — written by CreateShipmentStep</li>
     * </ul>
     *
     * Compensation steps read from this map to obtain the IDs they need to call
     * the cancel/refund APIs. Using a {@code HashMap} keeps steps decoupled — a step
     * only needs to know its own keys, not every possible field.
     */
    private final Map<String, Object> stepResults = new HashMap<>();

    /**
     * Ordered list of step names that have completed successfully.
     * Written by {@code SagaOrchestrator} after each successful {@code execute()} call.
     * Used for observability (persisted in {@code OrderState.stepResultsJson}) and
     * could be used for saga recovery/resume in a future implementation.
     */
    private final List<String> completedStepNames = new ArrayList<>();

    /**
     * Stores a result produced by a step so later steps or compensations can retrieve it.
     *
     * @param key   identifying key (use the step's constant, e.g. {@code RESERVATION_ID_KEY})
     * @param value the value to store (typically a String ID from a downstream service)
     */
    public void setStepResult(String key, Object value) {
        stepResults.put(key, value);
    }

    /**
     * Retrieves a step result by key.
     *
     * @param key the key used when the result was stored
     * @return the stored value, or {@code null} if the key is absent
     */
    public Object getStepResult(String key) {
        return stepResults.get(key);
    }

    /**
     * Convenience method that returns a step result as a {@code String}.
     * Calls {@code toString()} on the stored value, so it is safe even if the value
     * was stored as a non-String type.
     *
     * @param key the key used when the result was stored
     * @return the string representation of the stored value, or {@code null} if absent
     */
    public String getStepResultAsString(String key) {
        Object value = stepResults.get(key);
        return value != null ? value.toString() : null;
    }
}
