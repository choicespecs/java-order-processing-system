package com.example.orchestrator.steps;

import com.example.orchestrator.client.InventoryServiceClient;
import com.example.orchestrator.compensations.CompensationStep;
import com.example.orchestrator.exception.OrchestrationException;
import com.example.orchestrator.orchestrator.OrchestrationContext;
import com.example.orchestrator.orchestrator.OrchestrationStep;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Step 1 of 6: confirms all requested products are currently in stock.
 *
 * <p>This is a <em>read-only</em> check — it does not reserve or modify any inventory.
 * Because there are no side effects there is nothing to compensate, so {@link #getCompensation()}
 * returns {@code null}.
 *
 * <p>If any product is unavailable the step throws an {@link OrchestrationException} with the
 * list of unavailable product IDs in the message. The saga aborts immediately — no downstream
 * services are called and no compensation is needed.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ValidateInventoryStep implements OrchestrationStep {

    /** Feign client that communicates with the inventory service. */
    private final InventoryServiceClient inventoryClient;

    /** {@inheritDoc} */
    @Override
    public String getName() {
        return "ValidateInventory";
    }

    /**
     * Calls the inventory service to check availability for all items in the order.
     *
     * @param context contains the order request with the item list to validate
     * @throws OrchestrationException if one or more products are unavailable
     */
    @Override
    public void execute(OrchestrationContext context) {
        log.info("[{}] Validating inventory for {} item(s)",
                context.getOrderId(), context.getOrderRequest().getItems().size());

        // Build the validation request using the order's item list.
        var request = new InventoryServiceClient.ValidationRequest(
                context.getOrderId(),
                context.getOrderRequest().getItems()
        );

        var response = inventoryClient.validateInventory(request);

        // If any product is unavailable, fail fast — no point proceeding to reservation.
        if (!response.isAvailable()) {
            throw new OrchestrationException(
                    "Inventory unavailable for products: " + response.getUnavailableProductIds(),
                    context.getOrderId(), getName()
            );
        }

        log.info("[{}] Inventory validated — all products available", context.getOrderId());
    }

    /**
     * Returns {@code null} because validation has no side effects to undo.
     * No stock was reserved, so there is nothing to release on rollback.
     */
    @Override
    public CompensationStep getCompensation() {
        return null;
    }
}
