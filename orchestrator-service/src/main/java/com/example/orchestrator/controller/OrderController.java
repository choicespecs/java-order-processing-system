package com.example.orchestrator.controller;

import com.example.orchestrator.exception.OrchestrationException;
import com.example.orchestrator.model.OrderRequest;
import com.example.orchestrator.model.OrderResponse;
import com.example.orchestrator.orchestrator.OrderOrchestrator;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST controller that exposes the order lifecycle API under {@code /api/orders}.
 *
 * <p>All write operations are synchronous: {@code POST /api/orders} runs the full saga
 * before returning, so the HTTP response reflects the terminal order status. Clients
 * that submitted an order and received {@code 202 ACCEPTED} can poll
 * {@code GET /api/orders/{orderId}} until the status transitions to a terminal state.
 *
 * <p>HTTP status mapping:
 * <ul>
 *   <li>{@code 201 CREATED} — saga completed successfully</li>
 *   <li>{@code 202 ACCEPTED} — saga started but has not yet reached a terminal state</li>
 *   <li>{@code 422 UNPROCESSABLE_ENTITY} — saga failed or was compensated</li>
 * </ul>
 */
@Slf4j
@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderOrchestrator orderOrchestrator;

    /**
     * Submits a new order and runs it through the saga orchestrator synchronously.
     *
     * <p>The request body is validated via Bean Validation before reaching the handler.
     * The returned HTTP status code reflects the terminal saga outcome (see class-level
     * Javadoc for the mapping table).
     *
     * @param request the validated order payload containing customer ID, items, and address
     * @return a {@link ResponseEntity} wrapping the {@link OrderResponse} with an
     *         HTTP status that reflects the saga outcome
     */
    @PostMapping
    public ResponseEntity<OrderResponse> placeOrder(@Valid @RequestBody OrderRequest request) {
        log.info("Received order request for customer {}", request.getCustomerId());
        OrderResponse response = orderOrchestrator.processOrder(request);
        HttpStatus status = switch (response.getStatus()) {
            case COMPLETED -> HttpStatus.CREATED;
            case FAILED, COMPENSATED -> HttpStatus.UNPROCESSABLE_ENTITY;
            default -> HttpStatus.ACCEPTED;
        };
        return ResponseEntity.status(status).body(response);
    }

    /**
     * Retrieves the current status of an existing order.
     *
     * <p>Delegates to {@link OrderOrchestrator#getOrderStatus(String)}, which first checks
     * the Redis idempotency cache and falls back to the PostgreSQL {@code order_states} table.
     *
     * @param orderId the unique order identifier returned by {@code POST /api/orders}
     * @return {@code 200 OK} with the latest {@link OrderResponse} snapshot
     */
    @GetMapping("/{orderId}")
    public ResponseEntity<OrderResponse> getOrder(@PathVariable String orderId) {
        return ResponseEntity.ok(orderOrchestrator.getOrderStatus(orderId));
    }

    /**
     * Translates an {@link OrchestrationException} into a structured {@code 422} error response.
     *
     * <p>Logs the error with the order ID and step name to aid debugging, then returns an
     * {@link ErrorResponse} that exposes the same structured information to the caller
     * without leaking internal stack traces.
     *
     * @param ex the orchestration exception carrying order ID, step name, and message
     * @return {@code 422 UNPROCESSABLE_ENTITY} with an {@link ErrorResponse} body
     */
    @ExceptionHandler(OrchestrationException.class)
    public ResponseEntity<ErrorResponse> handleOrchestrationException(OrchestrationException ex) {
        log.error("Orchestration error for order {}: {}", ex.getOrderId(), ex.getMessage());
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse(ex.getMessage(), ex.getOrderId(), ex.getStepName()));
    }

    /**
     * Structured error payload returned when an orchestration exception is caught.
     *
     * @param message     human-readable description of what went wrong
     * @param orderId     the order ID that was being processed when the failure occurred
     * @param failedStep  the name of the saga step that threw the exception
     */
    record ErrorResponse(String message, String orderId, String failedStep) {}
}
