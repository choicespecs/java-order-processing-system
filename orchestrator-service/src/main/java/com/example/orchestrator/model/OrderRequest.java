package com.example.orchestrator.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Inbound DTO representing a request to place a new order.
 *
 * <p>Received by {@code OrderController.placeOrder()} and validated via Bean Validation
 * ({@code @Valid}) before being handed to the orchestrator. The object is also serialised
 * to JSON and stored in {@code order_states.order_request_json} for audit and recovery.
 *
 * <p>Idempotency: callers should supply a unique {@link #idempotencyKey} (e.g. a UUID
 * generated client-side). If the same key is submitted twice the second request returns
 * the original result without re-running the saga.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderRequest {

    /**
     * Identifier of the customer placing the order (e.g. "CUST-001").
     * Used in the payment request and notification message.
     */
    @NotBlank
    private String customerId;

    /**
     * One or more products the customer wishes to purchase.
     * Cannot be empty — an order with no items is rejected at validation time.
     */
    @NotEmpty
    private List<OrderItem> items;

    /**
     * Full postal address to deliver the order to.
     * Forwarded verbatim to the shipping service.
     */
    @NotBlank
    private String shippingAddress;

    /**
     * Optional caller-supplied key that makes order submission idempotent.
     *
     * <p>The orchestrator stores {@code idempotencyKey → orderId} in Redis with a 24-hour TTL.
     * If a request arrives with a key that already exists the original {@link OrderResponse}
     * is returned immediately — the saga does NOT run again.
     *
     * <p>Recommended format: {@code <customerId>-<clientGeneratedUUID>}.
     * Nullable; if omitted no idempotency check is performed.
     */
    private String idempotencyKey;
}
