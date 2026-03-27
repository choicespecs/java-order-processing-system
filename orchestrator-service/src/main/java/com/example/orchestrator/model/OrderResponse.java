package com.example.orchestrator.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Outbound DTO returned by {@code OrderController} for both order submission and status queries.
 *
 * <p>Callers should poll {@code GET /api/orders/{orderId}} until {@link #status} reaches a
 * terminal value: {@code COMPLETED}, {@code FAILED}, or {@code COMPENSATED}.
 *
 * <p>Built by {@code OrderOrchestrator.buildResponseFromState()} directly from the persisted
 * {@link OrderState} entity so the response always reflects the latest database truth.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderResponse {

    /** Unique identifier assigned to this order (UUID string). */
    private String orderId;

    /**
     * Current lifecycle state of the order.
     * See {@link OrderStatus} for the full state-machine description.
     */
    private OrderStatus status;

    /**
     * Human-readable summary of the current state.
     * On success this echoes the status name; on failure it contains the error message
     * from the step that failed (i.e. {@code OrderState.failureReason}).
     */
    private String message;

    /** Timestamp when the order row was first inserted into {@code order_states}. */
    private LocalDateTime createdAt;

    /** Timestamp of the most recent status change persisted to {@code order_states}. */
    private LocalDateTime updatedAt;
}
