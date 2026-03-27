package com.example.orchestrator.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * A single line item inside an {@link OrderRequest}.
 *
 * <p>Each item represents one distinct product the customer wants to purchase.
 * The orchestrator passes these items verbatim to the inventory and shipping
 * Feign clients so they can reserve the correct stock and pack the right goods.
 *
 * <p>Lombok generates {@code equals}, {@code hashCode}, {@code toString}, getters,
 * setters, a builder, and both no-arg and all-arg constructors.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderItem {

    /** Unique identifier of the product in the inventory catalogue (e.g. "PROD-001"). */
    private String productId;

    /** Human-readable product name included for logging and notification messages. */
    private String productName;

    /** Number of units requested; must be ≥ 1. */
    private int quantity;

    /**
     * Price per single unit in the order currency (USD).
     * {@code BigDecimal} is used instead of {@code double} to avoid floating-point
     * rounding errors when summing the order total for payment processing.
     */
    private BigDecimal unitPrice;
}
