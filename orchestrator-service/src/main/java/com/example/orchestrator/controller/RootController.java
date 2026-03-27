package com.example.orchestrator.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Handles the root ({@code GET /}) endpoint.
 *
 * <p>Returns a lightweight service discovery payload — useful for liveness checks and
 * for developers who land on the bare URL without knowing the API layout. This avoids
 * the Spring Whitelabel 404 page that would otherwise appear at {@code /}.
 */
@RestController
public class RootController {

    /**
     * Returns a JSON object identifying the service, its status, and its primary endpoints.
     *
     * <p>The {@code status} field is always {@code "UP"} at this point: if the application
     * failed to start the request would never reach this handler. For deeper health checks
     * use {@code GET /actuator/health}.
     *
     * @return an unmodifiable map with keys {@code service}, {@code status}, and
     *         {@code endpoints}
     */
    @GetMapping("/")
    public Map<String, Object> root() {
        return Map.of(
            "service", "order-orchestrator",
            "status", "UP",
            "endpoints", Map.of(
                "placeOrder",   "POST /api/orders",
                "getOrder",     "GET  /api/orders/{orderId}",
                "health",       "GET  /actuator/health"
            )
        );
    }
}
