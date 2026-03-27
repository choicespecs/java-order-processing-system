package com.example.notification;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Mock notification service. Logs notifications; always succeeds.
 */
@Slf4j
@RestController
@RequestMapping("/notifications")
public class NotificationController {

    /**
     * Logs a notification and immediately acknowledges receipt.
     *
     * <p>The notification is written to the application log at INFO level; no email or SMS
     * is actually sent. This endpoint always returns {@code 200 OK} — the orchestrator
     * treats {@code SendNotificationStep} as best-effort and does not compensate it even
     * if the call were to fail.
     *
     * @param request notification payload containing customer ID, order ID, type, and message
     * @return {@code 200 OK} once the notification is logged
     */
    @PostMapping("/send")
    public ResponseEntity<Void> sendNotification(@RequestBody NotificationRequest request) {
        log.info("[NOTIFICATION] customerId={} orderId={} type={} message={}",
                request.getCustomerId(), request.getOrderId(), request.getType(), request.getMessage());
        return ResponseEntity.ok().build();
    }

    /** Request body for {@code POST /notifications/send}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    static class NotificationRequest {
        /** Identifier of the customer who should receive the notification. */
        private String customerId;
        /** Identifier of the order this notification relates to. */
        private String orderId;
        /** Notification channel or event type (e.g. {@code "ORDER_CONFIRMED"}, {@code "ORDER_FAILED"}). */
        private String type;
        /** Human-readable notification body to be delivered to the customer. */
        private String message;
    }
}
