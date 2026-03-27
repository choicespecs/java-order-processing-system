package com.example.orchestrator.service;

import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.function.Supplier;

/**
 * Utility service that wraps arbitrary operations in a Resilience4j retry policy.
 *
 * <p><b>Configuration:</b> named retry instances are defined in {@code application.yml}
 * under {@code resilience4j.retry.instances}. The {@link RetryRegistry} bean is
 * auto-configured by the {@code resilience4j-spring-boot3} starter and picks up those
 * settings automatically.
 *
 * <p><b>Usage example (inside a saga step):</b>
 * <pre>{@code
 *   retryService.executeWithRetry("orderProcessing", () ->
 *       inventoryClient.reserveInventory(request));
 * }</pre>
 *
 * <p><b>Default behaviour</b> (when the named instance is not configured):
 * falls back to {@link RetryConfig#ofDefaults()} which retries up to 3 times with a
 * 500 ms wait between attempts.
 *
 * <p>Note: retry is not applied globally to all Feign calls in this implementation.
 * Steps can call this service explicitly when they want retry semantics, or the
 * Resilience4j {@code @Retry} annotation can be applied directly to Feign client methods
 * as a Phase 3 enhancement.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RetryService {

    /**
     * The Resilience4j registry that holds named retry configurations loaded from
     * {@code application.yml}.  Spring auto-configures this bean.
     */
    private final RetryRegistry retryRegistry;

    /**
     * Executes a {@link Supplier} with retry semantics defined by the named configuration.
     *
     * <p>If the named retry instance does not exist in the registry, Resilience4j creates
     * one on-the-fly using {@link RetryConfig#ofDefaults()} (3 attempts, 500 ms wait).
     *
     * @param <T>       the return type of the supplier
     * @param retryName the name of the retry configuration in {@code application.yml}
     *                  (e.g. {@code "orderProcessing"})
     * @param supplier  the operation to execute with retry
     * @return the result of the supplier on success
     * @throws RuntimeException the last exception thrown by the supplier after all attempts
     *                          are exhausted
     */
    public <T> T executeWithRetry(String retryName, Supplier<T> supplier) {
        // Look up (or create) the named retry instance from the registry.
        Retry retry = retryRegistry.retry(retryName, RetryConfig.ofDefaults());
        // Decorate the supplier with retry logic and invoke it.
        return Retry.decorateSupplier(retry, supplier).get();
    }

    /**
     * Executes a {@link Runnable} with retry semantics — convenience overload for
     * void operations (e.g. Feign calls that return no body).
     *
     * @param retryName the name of the retry configuration in {@code application.yml}
     * @param runnable  the void operation to execute with retry
     * @throws RuntimeException the last exception thrown by the runnable after all retries
     */
    public void executeWithRetry(String retryName, Runnable runnable) {
        // Delegate to the Supplier overload by wrapping the Runnable and discarding the result.
        executeWithRetry(retryName, () -> {
            runnable.run();
            return null;
        });
    }
}
