package com.example.orchestrator.model;

/**
 * Represents every possible lifecycle state of an order as it moves through the saga.
 *
 * <p>Normal happy-path progression:
 * <pre>
 *   PENDING → VALIDATING_INVENTORY → INVENTORY_VALIDATED → INVENTORY_RESERVED
 *           → PAYMENT_PROCESSED → SHIPMENT_CREATED → NOTIFICATION_SENT → COMPLETED
 * </pre>
 *
 * <p>Failure path:
 * <pre>
 *   (any state) → COMPENSATING → COMPENSATED   (rollback succeeded)
 *   (any state) → FAILED                        (unrecoverable error)
 * </pre>
 *
 * <p>The status is persisted in {@code order_states.status} and returned in every API response
 * so callers can poll until they see a terminal state (COMPLETED, FAILED, or COMPENSATED).
 */
public enum OrderStatus {

    /** Order received and saved; saga execution has not yet started. */
    PENDING,

    /** ValidateInventoryStep is in progress — checking product availability. */
    VALIDATING_INVENTORY,

    /** Inventory check passed; all requested products are available. */
    INVENTORY_VALIDATED,

    /** Inventory has been physically reserved; a reservationId has been assigned. */
    INVENTORY_RESERVED,

    /** Payment has been authorised and charged; a paymentId has been assigned. */
    PAYMENT_PROCESSED,

    /** Courier booking confirmed; a shipmentId and trackingNumber have been assigned. */
    SHIPMENT_CREATED,

    /** Order-confirmation notification dispatched to the customer. */
    NOTIFICATION_SENT,

    /**
     * All saga steps completed successfully.
     * This is a terminal state — no further transitions will occur.
     */
    COMPLETED,

    /**
     * A step failed and compensation is currently running in reverse order.
     * Transitions to COMPENSATED once all compensations finish.
     */
    COMPENSATING,

    /**
     * All compensation steps have run (best-effort).
     * This is a terminal state. Manual review may still be needed if any
     * compensation step itself failed (those failures are only logged).
     */
    COMPENSATED,

    /**
     * An unrecoverable error occurred.
     * This is a terminal state. Compensation may or may not have run
     * depending on where in the saga the failure happened.
     */
    FAILED
}
