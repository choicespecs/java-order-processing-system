package com.example.payment;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Mock payment service. Set PAYMENT_FAIL_RATE env var (0.0–1.0) to simulate failures.
 */
@Slf4j
@RestController
@RequestMapping("/payments")
public class PaymentController {

    private static final double FAIL_RATE = Double.parseDouble(
            System.getenv().getOrDefault("PAYMENT_FAIL_RATE", "0.0"));

    /**
     * Attempts to charge the customer for the given order.
     *
     * <p>When {@code PAYMENT_FAIL_RATE} is non-zero, a random fraction of calls returns
     * {@code 422 UNPROCESSABLE_ENTITY} to simulate a declined card or processor error,
     * triggering the saga's payment compensation path. On success, returns a synthetic
     * payment ID and a short transaction reference prefixed with {@code TXN-}.
     *
     * @param request payment details including order ID, customer ID, amount, and currency
     * @return {@code 200 OK} with a {@link PaymentResponse} on approval, or
     *         {@code 422 UNPROCESSABLE_ENTITY} on simulated failure
     */
    @PostMapping("/process")
    public ResponseEntity<PaymentResponse> processPayment(@RequestBody PaymentRequest request) {
        log.info("Processing payment for order {} — amount={} {}", request.getOrderId(), request.getAmount(), request.getCurrency());
        if (Math.random() < FAIL_RATE) {
            log.warn("Simulated payment failure for order {}", request.getOrderId());
            return ResponseEntity.unprocessableEntity().build();
        }
        String paymentId = UUID.randomUUID().toString();
        String transactionId = "TXN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        return ResponseEntity.ok(new PaymentResponse(paymentId, "APPROVED", transactionId));
    }

    /**
     * Issues a full refund for a previously processed payment (compensation action).
     *
     * <p>Called by {@code RefundPaymentCompensation} when the saga rolls back after a
     * downstream step failure. Always returns {@code 200 OK}.
     *
     * @param paymentId the payment ID returned by {@link #processPayment}
     * @return {@code 200 OK} once the refund is acknowledged
     */
    @PostMapping("/{paymentId}/refund")
    public ResponseEntity<Void> refundPayment(@PathVariable String paymentId) {
        log.info("Refunding payment {}", paymentId);
        return ResponseEntity.ok().build();
    }

    // --- DTOs ---

    /** Request body for {@code POST /payments/process}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    static class PaymentRequest {
        /** Unique identifier of the order being charged. */
        private String orderId;
        /** Identifier of the customer whose payment method will be charged. */
        private String customerId;
        /** Charge amount; uses {@link BigDecimal} to avoid floating-point rounding errors. */
        private BigDecimal amount;
        /** ISO 4217 currency code (e.g. {@code "USD"}, {@code "GBP"}). */
        private String currency;
    }

    /** Response body for {@code POST /payments/process}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    static class PaymentResponse {
        /** Opaque payment identifier; used to issue a refund via POST /{paymentId}/refund. */
        private String paymentId;
        /** Processor decision — always {@code "APPROVED"} in non-failure cases. */
        private String status;
        /** Short human-readable transaction reference prefixed with {@code TXN-}. */
        private String transactionId;
    }
}
