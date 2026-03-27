package com.example.orchestrator.steps;

import com.example.orchestrator.client.InventoryServiceClient;
import com.example.orchestrator.compensations.CompensationStep;
import com.example.orchestrator.compensations.ReleaseInventoryCompensation;
import com.example.orchestrator.orchestrator.OrchestrationContext;
import com.example.orchestrator.orchestrator.OrchestrationStep;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Step 2 of 6: physically reserves the requested stock in the inventory system.
 *
 * <p>After this step the items are held exclusively for this order — other orders cannot
 * reserve the same units until the reservation is either fulfilled (order completes) or
 * released (saga compensates).
 *
 * <p><b>Compensation:</b> {@link ReleaseInventoryCompensation} calls the inventory service
 * to free the reserved stock if a later step fails.
 *
 * <p><b>Output written to context:</b> {@value RESERVATION_ID_KEY} — the ID returned by the
 * inventory service, used by the compensation step to target the correct reservation.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReserveInventoryStep implements OrchestrationStep {

    /**
     * Key under which this step stores the reservation ID in {@link OrchestrationContext}.
     * Declared {@code public static final} so the compensation class can reference the same
     * constant without coupling to the step class's implementation.
     */
    public static final String RESERVATION_ID_KEY = "reservationId";

    /** Feign client for the inventory service. */
    private final InventoryServiceClient inventoryClient;

    /** Injected compensation — returned from {@link #getCompensation()} to roll back this step. */
    private final ReleaseInventoryCompensation compensation;

    /** {@inheritDoc} */
    @Override
    public String getName() {
        return "ReserveInventory";
    }

    /**
     * Calls the inventory service to reserve all items in the order.
     * Stores the returned {@code reservationId} in the context for later use by
     * {@link ReleaseInventoryCompensation}.
     *
     * @param context contains the order request; {@value RESERVATION_ID_KEY} is written on success
     */
    @Override
    public void execute(OrchestrationContext context) {
        log.info("[{}] Reserving inventory", context.getOrderId());

        var request = new InventoryServiceClient.ReservationRequest(
                context.getOrderId(),
                context.getOrderRequest().getItems()
        );

        var response = inventoryClient.reserveInventory(request);

        // Store the reservation ID so the compensation can release it if needed.
        context.setStepResult(RESERVATION_ID_KEY, response.getReservationId());

        log.info("[{}] Inventory reserved — reservationId={}",
                context.getOrderId(), response.getReservationId());
    }

    /**
     * Returns the compensation that releases the reservation created by this step.
     *
     * @return {@link ReleaseInventoryCompensation}, never {@code null}
     */
    @Override
    public CompensationStep getCompensation() {
        return compensation;
    }
}
