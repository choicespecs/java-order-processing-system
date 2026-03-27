package com.example.orchestrator.client;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * Feign client for the notification service.
 *
 * <p>URL is resolved from {@code services.notification.url} (default {@code http://localhost:8084}).
 * Override via {@code NOTIFICATION_SERVICE_URL} environment variable in Docker Compose.
 *
 * <p>The notification service is intentionally simple: it accepts a message and dispatches
 * it (in production this would be email, SMS, or push notification). The orchestrator does
 * not wait for delivery confirmation beyond the HTTP 200 response.
 *
 * <p><b>Note:</b> this is the only client with no compensation counterpart. Notifications
 * are not retracted when an order is rolled back. In a production system you might send a
 * separate "order cancelled" notification via a dedicated endpoint instead.
 */
@FeignClient(name = "notification-service", url = "${services.notification.url}")
public interface NotificationServiceClient {

    /**
     * Dispatches a notification to the specified customer.
     *
     * @param request the notification payload including customer ID, order ID, type, and message
     */
    @PostMapping("/notifications/send")
    void sendNotification(@RequestBody NotificationRequest request);

    // -------------------------------------------------------------------------
    // DTOs
    // -------------------------------------------------------------------------

    /** Request body for {@link #sendNotification}. */
    @Data @NoArgsConstructor @AllArgsConstructor
    class NotificationRequest {
        /** ID of the customer who should receive the notification. */
        private String customerId;
        /** Order ID included in the notification body for customer reference. */
        private String orderId;
        /**
         * Logical notification type used by the notification service to select the correct
         * template or channel (e.g. {@code "ORDER_CONFIRMED"}, {@code "ORDER_CANCELLED"}).
         */
        private String type;
        /** The notification body text to deliver to the customer. */
        private String message;
    }
}
