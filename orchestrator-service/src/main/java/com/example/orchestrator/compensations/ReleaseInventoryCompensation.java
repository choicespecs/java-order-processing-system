package com.example.orchestrator.compensations;

import com.example.orchestrator.client.InventoryServiceClient;
import com.example.orchestrator.orchestrator.OrchestrationContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Compensation for {@link com.example.orchestrator.steps.ReserveInventoryStep}.
 *
 * <p>Calls the inventory service to release the reservation that was created during the
 * forward step, making the reserved stock available to other orders again.
 *
 * <p><b>When this runs:</b> any time a step <em>after</em> ReserveInventoryStep fails —
 * i.e. ProcessPaymentStep, CreateShipmentStep, or SendNotificationStep throws an exception.
 *
 * <p><b>Idempotency note:</b> if the inventory service's DELETE endpoint is not idempotent
 * and this compensation is called twice (e.g. on a retry), the second call may return 404.
 * Implementations should treat a 404 as success (reservation already released).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReleaseInventoryCompensation implements CompensationStep {

    /**
     * Context key under which {@link com.example.orchestrator.steps.ReserveInventoryStep}
     * stored the reservation ID.  Must match {@code ReserveInventoryStep.RESERVATION_ID_KEY}.
     */
    static final String RESERVATION_ID_KEY = "reservationId";

    /** Feign client used to call the inventory service's release endpoint. */
    private final InventoryServiceClient inventoryClient;

    /** {@inheritDoc} */
    @Override
    public String getName() {
        return "ReleaseInventory";
    }

    /**
     * Releases the inventory reservation stored in the context.
     *
     * <p>If no {@code reservationId} is found in the context the compensation is skipped with
     * a warning — this can happen if ReserveInventoryStep failed before writing the ID, in
     * which case there is nothing to release.
     *
     * @param context the saga context; must contain {@code "reservationId"} if the
     *                reservation was successfully created
     */
    @Override
    public void compensate(OrchestrationContext context) {
        // Guard: reservation may not exist if ReserveInventoryStep failed mid-execution.
        String reservationId = context.getStepResultAsString(RESERVATION_ID_KEY);
        if (reservationId == null) {
            log.warn("[{}] No reservationId in context — skipping inventory release",
                    context.getOrderId());
            return;
        }

        log.info("[{}] Releasing inventory reservation {}", context.getOrderId(), reservationId);
        inventoryClient.releaseReservation(reservationId);
        log.info("[{}] Inventory reservation {} released successfully",
                context.getOrderId(), reservationId);
    }
}
