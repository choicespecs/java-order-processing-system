package com.example.orchestrator.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Receives async callbacks from backend services.
 * Extend this as services are upgraded from sync Feign calls to async event-driven patterns.
 */
@Slf4j
@RestController
@RequestMapping("/api/webhooks")
public class WebhookController {

    /**
     * Accepts an asynchronous payment outcome callback from the payment service.
     *
     * <p>Currently a stub: the payload is logged and a {@code 200 OK} is returned so that
     * the caller does not retry. Once the orchestrator is extended to support async payment
     * flows, this handler should look up the pending {@code OrderState} by the payment
     * reference in the payload and advance or compensate the saga accordingly.
     *
     * @param payload raw JSON body sent by the payment provider; structure is provider-specific
     * @return {@code 200 OK} to acknowledge receipt
     */
    @PostMapping("/payment")
    public ResponseEntity<Void> paymentWebhook(@RequestBody Map<String, Object> payload) {
        log.info("Received payment webhook: {}", payload);
        // TODO: update order state based on async payment outcome
        return ResponseEntity.ok().build();
    }

    /**
     * Accepts an asynchronous shipment status update from the shipping service.
     *
     * <p>Currently a stub: the payload is logged and a {@code 200 OK} is returned so that
     * the caller does not retry. A full implementation would resolve the {@code OrderState}
     * by shipment ID and update the delivery status or trigger downstream notifications.
     *
     * @param payload raw JSON body sent by the courier/fulfilment provider
     * @return {@code 200 OK} to acknowledge receipt
     */
    @PostMapping("/shipping")
    public ResponseEntity<Void> shippingWebhook(@RequestBody Map<String, Object> payload) {
        log.info("Received shipping webhook: {}", payload);
        // TODO: update order state based on async shipping outcome
        return ResponseEntity.ok().build();
    }
}
