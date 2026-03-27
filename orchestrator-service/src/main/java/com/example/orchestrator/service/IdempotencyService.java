package com.example.orchestrator.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Redis-backed idempotency store that maps caller-supplied keys to order IDs.
 *
 * <p><b>Purpose:</b> prevents the saga from running twice for the same logical request.
 * Callers generate a unique idempotency key (e.g. a UUID) before sending an order. If
 * the network drops after the server processes the request but before the client receives
 * the response, the client can safely retry with the same key and get back the original
 * result without double-charging or double-reserving.
 *
 * <p><b>Storage:</b> each entry is stored in Redis as a simple string key-value pair:
 * <pre>  idempotency:{callerKey} → orderId</pre>
 * with a 24-hour TTL. After 24 hours the key expires and a resubmission would be treated
 * as a new order — this matches most payment industry conventions.
 *
 * <p><b>Atomicity note:</b> {@link #register} and the saga start are not wrapped in a
 * distributed transaction. The key is registered in Redis <em>before</em> the saga starts
 * so concurrent duplicate requests see the key immediately. In a failure scenario where
 * the saga fails after registration, the key will still block retries — callers should
 * check the order status using the returned {@code orderId} rather than assuming failure
 * means they can resubmit with the same key.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IdempotencyService {

    /** Redis key prefix to namespace idempotency entries and avoid collisions with other data. */
    private static final String KEY_PREFIX = "idempotency:";

    /**
     * Time-to-live for each idempotency entry.
     * 24 hours aligns with common payment industry retry windows.
     */
    private static final Duration TTL = Duration.ofHours(24);

    /**
     * Spring's Redis template for string operations.
     * Auto-configured from {@code spring.data.redis} properties in {@code application.yml}.
     */
    private final StringRedisTemplate redisTemplate;

    /**
     * Registers a new idempotency key → orderId mapping in Redis.
     *
     * <p>Should be called <em>before</em> the saga starts executing so that any concurrent
     * request with the same key is blocked immediately rather than starting a second saga.
     *
     * @param idempotencyKey the caller-supplied key (from {@code OrderRequest.idempotencyKey})
     * @param orderId        the UUID assigned to this order
     */
    public void register(String idempotencyKey, String orderId) {
        // Construct the namespaced Redis key.
        String redisKey = KEY_PREFIX + idempotencyKey;
        redisTemplate.opsForValue().set(redisKey, orderId, TTL);
        log.debug("Registered idempotency mapping: key={} → orderId={}", idempotencyKey, orderId);
    }

    /**
     * Looks up whether an idempotency key has already been processed.
     *
     * @param idempotencyKey the caller-supplied key to check
     * @return the {@code orderId} of the previously processed order, or {@code null}
     *         if this key has not been seen within the TTL window
     */
    public String getExistingOrderId(String idempotencyKey) {
        // Returns null automatically when the key is absent or has expired.
        return redisTemplate.opsForValue().get(KEY_PREFIX + idempotencyKey);
    }
}
