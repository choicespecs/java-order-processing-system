package com.example.orchestrator.repository;

import com.example.orchestrator.model.OrderState;
import com.example.orchestrator.model.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link OrderState} persistence.
 *
 * <p>Spring generates the implementation at startup by introspecting the method names.
 * No SQL or JPQL is needed for these simple lookups.
 *
 * <p><b>Primary key:</b> {@code orderId} (String UUID). Used by the orchestrator for
 * the happy-path read-modify-write cycle.
 *
 * <p><b>Inherited from {@link JpaRepository}:</b>
 * {@code save()}, {@code findById()}, {@code findAll()}, {@code deleteById()}, etc.
 */
@Repository
public interface OrderStateRepository extends JpaRepository<OrderState, String> {

    /**
     * Looks up an order by its caller-supplied idempotency key.
     *
     * <p>Used by {@link com.example.orchestrator.service.IdempotencyService} as a fallback
     * when the Redis cache has expired but the caller is re-submitting with the same key.
     * The {@code idempotency_key} column has a UNIQUE index for O(log n) lookup performance.
     *
     * @param idempotencyKey the caller-supplied key from {@code OrderRequest.idempotencyKey}
     * @return the matching order, or {@link Optional#empty()} if the key has not been seen before
     */
    Optional<OrderState> findByIdempotencyKey(String idempotencyKey);

    /**
     * Returns all orders currently in the given status.
     *
     * <p>Useful for admin dashboards and background recovery jobs (e.g. find all FAILED
     * orders for manual review, or find all PENDING orders that may need saga resumption
     * after a service restart).
     *
     * @param status the status to filter by
     * @return a list of matching orders; empty list if none found
     */
    List<OrderState> findByStatus(OrderStatus status);
}
