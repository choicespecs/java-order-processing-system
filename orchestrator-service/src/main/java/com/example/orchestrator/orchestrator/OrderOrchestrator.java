package com.example.orchestrator.orchestrator;

import com.example.orchestrator.exception.OrchestrationException;
import com.example.orchestrator.model.OrderRequest;
import com.example.orchestrator.model.OrderResponse;
import com.example.orchestrator.model.OrderState;
import com.example.orchestrator.model.OrderStatus;
import com.example.orchestrator.repository.OrderStateRepository;
import com.example.orchestrator.service.IdempotencyService;
import com.example.orchestrator.steps.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Order-specific entry point for the saga.
 *
 * <p><b>Responsibilities:</b>
 * <ol>
 *   <li><b>Idempotency</b> — checks Redis before execution; if the key was seen before,
 *       returns the original result without re-running the saga.</li>
 *   <li><b>State persistence</b> — writes an {@link OrderState} row to PostgreSQL before
 *       and after the saga so the order is always recoverable.</li>
 *   <li><b>Step wiring</b> — constructs the ordered step list and delegates execution to
 *       the generic {@link SagaOrchestrator}.</li>
 *   <li><b>Response building</b> — maps the persisted {@link OrderState} to an
 *       {@link OrderResponse} DTO.</li>
 * </ol>
 *
 * <p><b>Step order (defined in constructor):</b>
 * <pre>
 *   1. ValidateInventory   — read-only; no compensation
 *   2. ReserveInventory    → ReleaseInventoryCompensation
 *   3. ProcessPayment      → RefundPaymentCompensation
 *   4. CreateShipment      → CancelShipmentCompensation
 *   5. SendNotification    — fire-and-forget; no compensation
 *   6. CompleteOrder       — sets status to COMPLETED; no compensation
 * </pre>
 */
@Slf4j
@Service
public class OrderOrchestrator {

    /** Generic saga engine — stateless; shared across all orders. */
    private final SagaOrchestrator sagaOrchestrator;

    /** JPA repository for reading and writing {@link OrderState} rows. */
    private final OrderStateRepository orderStateRepository;

    /** Redis-backed idempotency checker. */
    private final IdempotencyService idempotencyService;

    /** Jackson mapper used to serialise OrderRequest and step results to JSON for storage. */
    private final ObjectMapper objectMapper;

    /**
     * Immutable ordered list of steps built once at construction time.
     * Using {@code List.of()} ensures no step is accidentally added or removed at runtime.
     */
    private final List<OrchestrationStep> steps;

    /**
     * Constructor-injection is used instead of field injection so the step order is
     * explicitly declared and easy to read.  Adding a new step requires injecting it here
     * and inserting it at the correct position in the {@code List.of()} call.
     */
    public OrderOrchestrator(
            SagaOrchestrator sagaOrchestrator,
            OrderStateRepository orderStateRepository,
            IdempotencyService idempotencyService,
            ObjectMapper objectMapper,
            ValidateInventoryStep validateInventoryStep,
            ReserveInventoryStep reserveInventoryStep,
            ProcessPaymentStep processPaymentStep,
            CreateShipmentStep createShipmentStep,
            SendNotificationStep sendNotificationStep,
            CompleteOrderStep completeOrderStep) {
        this.sagaOrchestrator = sagaOrchestrator;
        this.orderStateRepository = orderStateRepository;
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper;

        // Defines the canonical execution order of the saga.
        // Steps at the beginning (ValidateInventory) have no compensation because they have
        // no side effects. Steps in the middle (Reserve, Payment, Shipment) each have a
        // compensation that undoes their external call.
        this.steps = List.of(
                validateInventoryStep,
                reserveInventoryStep,
                processPaymentStep,
                createShipmentStep,
                sendNotificationStep,
                completeOrderStep
        );
    }

    /**
     * Processes an incoming order request end-to-end.
     *
     * <p>Execution flow:
     * <ol>
     *   <li>If an idempotency key is present and already seen, return the existing result.</li>
     *   <li>Generate a new {@code orderId} (UUID).</li>
     *   <li>Persist initial {@link OrderState} with status {@code PENDING}.</li>
     *   <li>Register the idempotency key in Redis (before saga starts, to block concurrent
     *       duplicates with the same key).</li>
     *   <li>Build an {@link OrchestrationContext} and delegate to {@link SagaOrchestrator}.</li>
     *   <li>Persist the final state ({@code COMPLETED} or {@code FAILED}/{@code COMPENSATED}).</li>
     *   <li>Return an {@link OrderResponse} built from the persisted state.</li>
     * </ol>
     *
     * <p>{@code @Transactional} ensures that the initial PENDING insert and any subsequent
     * read-modify-write on {@link OrderState} participate in the same DB transaction per
     * request, protecting against partial writes.
     *
     * @param request the validated incoming order request
     * @return an {@link OrderResponse} reflecting the final status of the order
     */
    @Transactional
    public OrderResponse processOrder(OrderRequest request) {
        // --- Idempotency check -------------------------------------------------
        // If we have already processed a request with this key, return the stored result
        // without running the saga again. This protects against client retries.
        if (request.getIdempotencyKey() != null) {
            String existingOrderId = idempotencyService.getExistingOrderId(request.getIdempotencyKey());
            if (existingOrderId != null) {
                log.info("Duplicate request — idempotency key {} maps to existing order {}",
                        request.getIdempotencyKey(), existingOrderId);
                return buildResponseFromState(
                        orderStateRepository.findById(existingOrderId).orElseThrow());
            }
        }

        // --- Order initialisation ---------------------------------------------
        String orderId = UUID.randomUUID().toString();
        log.info("[{}] Starting order processing for customer {}", orderId, request.getCustomerId());

        // Persist PENDING state immediately so the order is visible/queryable even before
        // any backend service is called. This also ensures we have a row to update later.
        OrderState state = persistState(orderId, request, OrderStatus.PENDING, null, null);

        // --- Idempotency registration ------------------------------------------
        // Register BEFORE starting the saga so that any concurrent duplicate submission
        // with the same key (arriving milliseconds later) hits the idempotency guard above
        // rather than spinning up a second saga for the same order.
        if (request.getIdempotencyKey() != null) {
            idempotencyService.register(request.getIdempotencyKey(), orderId);
        }

        // --- Saga execution ---------------------------------------------------
        OrchestrationContext context = new OrchestrationContext();
        context.setOrderId(orderId);
        context.setIdempotencyKey(request.getIdempotencyKey());
        context.setOrderRequest(request);
        context.setCurrentStatus(OrderStatus.PENDING);

        try {
            sagaOrchestrator.executeSaga(steps, context);
            // Happy path: all steps completed; persist the COMPLETED status and step results.
            state = persistState(orderId, request, OrderStatus.COMPLETED,
                    serializeStepResults(context), null);
        } catch (Exception e) {
            // Failure path: determine whether compensation ran successfully.
            // COMPENSATED means all rollbacks ran (even if some failed internally).
            // FAILED means compensation was not attempted or context was not updated.
            OrderStatus finalStatus = context.getCurrentStatus() == OrderStatus.COMPENSATED
                    ? OrderStatus.COMPENSATED : OrderStatus.FAILED;
            state = persistState(orderId, request, finalStatus,
                    serializeStepResults(context), context.getFailureReason());
            log.error("[{}] Order processing ended with status={}", orderId, finalStatus);
        }

        return buildResponseFromState(state);
    }

    /**
     * Retrieves the current status of an existing order by ID.
     *
     * @param orderId the order to look up
     * @return an {@link OrderResponse} reflecting the latest persisted state
     * @throws OrchestrationException if no order with the given ID exists
     */
    public OrderResponse getOrderStatus(String orderId) {
        OrderState state = orderStateRepository.findById(orderId)
                .orElseThrow(() -> new OrchestrationException(
                        "Order not found: " + orderId, orderId, "getOrderStatus"));
        return buildResponseFromState(state);
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    /**
     * Reads the existing {@link OrderState} for this order (if any), applies the new field
     * values, and saves the result. Uses {@code findById} + conditional create so the same
     * method handles both the initial insert (PENDING) and subsequent updates.
     *
     * @param orderId        the order being persisted
     * @param request        the original request (serialised to JSON)
     * @param status         the new status to set
     * @param stepResultsJson JSON-serialised map of step result IDs, or {@code null}
     * @param failureReason  the failure message, or {@code null} on success
     * @return the saved {@link OrderState}
     */
    private OrderState persistState(String orderId, OrderRequest request, OrderStatus status,
                                    String stepResultsJson, String failureReason) {
        // Load existing row or create a new skeleton; avoids overwriting the @Version counter.
        OrderState state = orderStateRepository.findById(orderId)
                .orElseGet(() -> OrderState.builder()
                        .orderId(orderId)
                        .idempotencyKey(request.getIdempotencyKey())
                        .version(0L)  // Hibernate will manage this on insert
                        .build());

        state.setStatus(status);
        state.setOrderRequestJson(serializeRequest(request));
        state.setStepResultsJson(stepResultsJson);
        state.setFailureReason(failureReason);

        return orderStateRepository.save(state);
    }

    /**
     * Maps a persisted {@link OrderState} entity to the {@link OrderResponse} DTO returned
     * to the client.
     *
     * <p>The {@code message} field is set to the failure reason when present, otherwise
     * it echoes the status name so the response always has a human-readable summary.
     *
     * @param state the persisted state to convert
     * @return a populated {@link OrderResponse}
     */
    private OrderResponse buildResponseFromState(OrderState state) {
        return OrderResponse.builder()
                .orderId(state.getOrderId())
                .status(state.getStatus())
                // Show failure reason to the client if one exists; otherwise show the status name.
                .message(state.getFailureReason() != null
                        ? state.getFailureReason()
                        : state.getStatus().name())
                .createdAt(state.getCreatedAt())
                .updatedAt(state.getUpdatedAt())
                .build();
    }

    /**
     * Serialises the {@link OrderRequest} to a JSON string for storage in
     * {@code order_states.order_request_json}.  Returns {@code null} on serialisation
     * failure so a JSON error never prevents the order from being saved.
     */
    private String serializeRequest(OrderRequest request) {
        try {
            return objectMapper.writeValueAsString(request);
        } catch (JsonProcessingException e) {
            log.warn("Failed to serialise order request for storage: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Serialises the step results map from the context to a JSON string for storage in
     * {@code order_states.step_results_json}.  Returns {@code null} on failure.
     */
    private String serializeStepResults(OrchestrationContext context) {
        try {
            return objectMapper.writeValueAsString(context.getStepResults());
        } catch (JsonProcessingException e) {
            log.warn("[{}] Failed to serialise step results for storage: {}",
                    context.getOrderId(), e.getMessage());
            return null;
        }
    }
}
