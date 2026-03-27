package com.example.orchestrator.client;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

/**
 * Feign client for the payment service.
 *
 * <p>URL is resolved from {@code services.payment.url} (default {@code http://localhost:8082}).
 * In Docker Compose the environment variable {@code PAYMENT_SERVICE_URL} overrides this.
 *
 * <p>A non-2xx HTTP response from the payment service (e.g. 402 Payment Required or
 * 422 Unprocessable Entity) will cause Feign to throw {@code FeignException}, which the
 * saga treats as a failure and triggers compensation (release inventory).
 */
@FeignClient(name = "payment-service", url = "${services.payment.url}")
public interface PaymentServiceClient {

    /**
     * Charges the customer for the order total.
     *
     * @param request payment details including amount and currency
     * @return payment confirmation with a gateway-assigned payment ID and transaction reference
     */
    @PostMapping("/payments/process")
    PaymentResponse processPayment(@RequestBody PaymentRequest request);

    /**
     * Issues a full refund for a previously processed payment.
     * Called by {@link com.example.orchestrator.compensations.RefundPaymentCompensation}.
     *
     * @param paymentId the ID returned by {@link #processPayment}
     */
    @PostMapping("/payments/{paymentId}/refund")
    void refundPayment(@PathVariable("paymentId") String paymentId);

    // -------------------------------------------------------------------------
    // DTOs
    // -------------------------------------------------------------------------

    /** Request body for {@link #processPayment}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    class PaymentRequest {
        /** Correlates the payment record with the order in the payment service's logs. */
        private String orderId;
        /** Identifies the customer's payment method / account on the payment service side. */
        private String customerId;
        /**
         * Total amount to charge. Computed by {@link com.example.orchestrator.steps.ProcessPaymentStep}
         * as the sum of {@code unitPrice × quantity} for all items. Uses {@link BigDecimal}
         * to avoid floating-point precision errors.
         */
        private BigDecimal amount;
        /** ISO 4217 currency code (e.g. "USD"). Hardcoded to USD in the current implementation. */
        private String currency;
    }

    /** Response from {@link #processPayment}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    class PaymentResponse {
        /**
         * Unique identifier assigned by the payment service.
         * Stored in the saga context under {@code "paymentId"} and passed to
         * {@link #refundPayment} if compensation is needed.
         */
        private String paymentId;
        /** Human-readable status from the payment gateway (e.g. "APPROVED", "DECLINED"). */
        private String status;
        /** External transaction reference from the payment network (e.g. a bank auth code). */
        private String transactionId;
    }
}
