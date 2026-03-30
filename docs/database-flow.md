# Database Information & Flow

Covers the PostgreSQL schema, how and when rows are written, what each column holds at each stage, and how Redis complements the database for idempotency.

---

## Infrastructure overview

| Store      | Role                                              | Port (host) |
|------------|---------------------------------------------------|-------------|
| PostgreSQL | Durable order state — survives restarts           | 5433        |
| Redis      | Short-lived idempotency cache — 24-hour TTL       | 6379        |

PostgreSQL is the source of truth. Redis is a fast-path guard that prevents duplicate sagas from running; if Redis is flushed, the saga can still be looked up in PostgreSQL via `findByIdempotencyKey`.

---

## Schema

One table: `order_states`. Created by Flyway migration `V1__create_order_state_table.sql`.

```sql
CREATE TABLE order_states (
    order_id          VARCHAR(36)   PRIMARY KEY,
    idempotency_key   VARCHAR(255)  UNIQUE,
    status            VARCHAR(50)   NOT NULL,
    order_request_json TEXT,
    step_results_json  TEXT,
    failure_reason     TEXT,
    created_at        TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMP     NOT NULL DEFAULT NOW(),
    version           BIGINT        NOT NULL DEFAULT 0
);
```

### Column reference

| Column               | Written by         | When                        | Notes                                                               |
|----------------------|--------------------|-----------------------------|---------------------------------------------------------------------|
| `order_id`           | `OrderOrchestrator`| Before saga starts          | UUID — `UUID.randomUUID().toString()`                               |
| `idempotency_key`    | `OrderOrchestrator`| Before saga starts          | Caller-supplied; nullable; UNIQUE constraint                        |
| `status`             | `OrderOrchestrator`| Before and after saga       | `PENDING` → `COMPLETED` / `FAILED` / `COMPENSATED`                 |
| `order_request_json` | `OrderOrchestrator`| Before and after saga       | Full request body as JSON; kept for audit and potential replay      |
| `step_results_json`  | `OrderOrchestrator`| After saga completes        | Map of step outputs (`reservationId`, `paymentId`, `shipmentId`, …) |
| `failure_reason`     | `OrderOrchestrator`| After saga fails            | Exception message from the failing step; null on success            |
| `created_at`         | Hibernate          | On insert only              | `@CreationTimestamp` — never overwritten                            |
| `updated_at`         | Hibernate          | On every `save()`           | `@UpdateTimestamp` — reflects last state change                     |
| `version`            | Hibernate          | On every `UPDATE`           | Optimistic lock counter; prevents concurrent overwrites             |

### Indexes

| Index                               | Column            | Benefit                                       |
|-------------------------------------|-------------------|-----------------------------------------------|
| `order_states_pkey`                 | `order_id`        | Primary key — all per-order lookups           |
| `idx_order_states_idempotency_key`  | `idempotency_key` | O(log n) idempotency lookup on every request  |
| `idx_order_states_status`           | `status`          | Filter by status without full-table scan      |
| `idx_order_states_created_at`       | `created_at DESC` | Time-ordered listing of recent orders         |

---

## Write flow

Every order causes exactly **two writes** to PostgreSQL under normal operation.

```
POST /api/orders
        │
        ▼
1. Idempotency check (Redis)
   ├── Key found → return existing row from PostgreSQL (0 writes)
   └── Key not found → continue
        │
        ▼
2. WRITE #1 — INSERT row, status = PENDING
   (order_id, idempotency_key, status, order_request_json)
        │
        ▼
3. Register idempotency key in Redis  (idempotency:{key} → orderId, TTL 24h)
        │
        ▼
4. Run saga steps:
   ValidateInventory → ReserveInventory → ProcessPayment
   → CreateShipment → SendNotification → CompleteOrder
        │
        ├── All steps succeed
        │       │
        │       ▼
        │   WRITE #2 — UPDATE row, status = COMPLETED
        │   (status, step_results_json, updated_at, version++)
        │
        └── A step fails → compensations run in reverse
                │
                ▼
            WRITE #2 — UPDATE row, status = FAILED or COMPENSATED
            (status, step_results_json, failure_reason, updated_at, version++)
```

### Status progression

```
PENDING  ──(all steps succeed)──►  COMPLETED

PENDING  ──(step fails)──►  COMPENSATING  ──(compensations done)──►  COMPENSATED

PENDING  ──(step fails, compensation not attempted)──►  FAILED
```

`COMPENSATING` is an in-flight status held in the `OrchestrationContext` only — it is never written to the database. The database only ever stores the four terminal-or-initial statuses above.

---

## What each column contains at each stage

### After WRITE #1 (PENDING)

| Column               | Value                                           |
|----------------------|-------------------------------------------------|
| `order_id`           | `"a3f2..."`  (UUID)                             |
| `idempotency_key`    | `"client-key-abc"` or `NULL`                   |
| `status`             | `"PENDING"`                                     |
| `order_request_json` | `{"customerId":"c1","items":[...],"shippingAddress":"..."}` |
| `step_results_json`  | `NULL`                                          |
| `failure_reason`     | `NULL`                                          |
| `version`            | `0`                                             |

### After WRITE #2 — success (COMPLETED)

| Column               | Value                                           |
|----------------------|-------------------------------------------------|
| `status`             | `"COMPLETED"`                                   |
| `step_results_json`  | `{"reservationId":"r-1","paymentId":"p-7","shipmentId":"s-3","trackingNumber":"TRK-99","completedSteps":["ValidateInventory","ReserveInventory","ProcessPayment","CreateShipment","SendNotification","CompleteOrder"]}` |
| `failure_reason`     | `NULL`                                          |
| `version`            | `1`                                             |

### After WRITE #2 — failure (COMPENSATED)

| Column               | Value                                           |
|----------------------|-------------------------------------------------|
| `status`             | `"COMPENSATED"`                                 |
| `step_results_json`  | Partial map — only keys written before the failing step |
| `failure_reason`     | `"Payment declined: insufficient funds"`        |
| `version`            | `1`                                             |

---

## Idempotency: PostgreSQL + Redis together

```
Incoming request  ──►  IdempotencyService.getExistingOrderId(key)
                               │
                    Redis hit (key found, < 24h old)
                               │
                               ▼
                    Return cached orderId
                               │
                               ▼
                    orderStateRepository.findById(orderId)
                               │
                               ▼
                    Return existing OrderResponse  (no saga re-run)


                    Redis miss (key absent or expired)
                               │
                               ▼
                    Run full saga
                               │
                               ▼
                    IdempotencyService.register(key, orderId)
                    → Redis: idempotency:{key} = orderId  (TTL 24h)
```

Redis key format: `idempotency:{caller-supplied-key}`

If Redis is flushed or the TTL expires, the next retry with the same key will bypass the Redis check. `OrderStateRepository.findByIdempotencyKey()` provides a PostgreSQL fallback — though note `OrderOrchestrator` currently uses `findById` after the Redis hit and does not call `findByIdempotencyKey` as a fallback. A future improvement would add this fallback to fully survive Redis restarts.

---

## Optimistic locking

The `version` column prevents two concurrent threads from overwriting the same row.

```
Thread A reads row (version=0)          Thread B reads row (version=0)
Thread A calls save() → UPDATE WHERE version=0  ✓ succeeds, version→1
Thread B calls save() → UPDATE WHERE version=0  ✗ fails — OptimisticLockException
```

Hibernate manages the version column automatically. The orchestrator does not set it manually except on the initial builder (`version(0L)` is a hint for the first insert).

---

## Flyway migration history

Flyway records every applied migration in `flyway_schema_history`. Query it to confirm which migrations have run:

```sql
SELECT version, description, installed_on, success
FROM flyway_schema_history
ORDER BY installed_rank;
```

Expected output after a clean start:

| version | description               | success |
|---------|---------------------------|---------|
| 1       | create order state table  | true    |

If `success = false`, the application will refuse to start on the next boot until the failed migration is repaired or deleted from the history table.

---

## Useful diagnostic queries

### Current order counts by status
```sql
SELECT status, COUNT(*) AS total
FROM order_states
GROUP BY status
ORDER BY total DESC;
```

### Recent orders with failure details
```sql
SELECT order_id, status, failure_reason, created_at
FROM order_states
WHERE status IN ('FAILED', 'COMPENSATED')
ORDER BY created_at DESC
LIMIT 20;
```

### Inspect step results for one order
```sql
SELECT order_id,
       status,
       step_results_json::json,
       order_request_json::json,
       failure_reason
FROM order_states
WHERE order_id = '<paste-order-id>';
```

### Orders stuck in PENDING (potential saga crash)
```sql
SELECT order_id, created_at, NOW() - created_at AS age
FROM order_states
WHERE status = 'PENDING'
  AND created_at < NOW() - INTERVAL '5 minutes'
ORDER BY created_at;
```

A PENDING row older than a few seconds means the saga never completed — either the service crashed mid-run or the transaction was never committed.

### Duplicate idempotency key check
```sql
SELECT idempotency_key, COUNT(*) AS count
FROM order_states
WHERE idempotency_key IS NOT NULL
GROUP BY idempotency_key
HAVING COUNT(*) > 1;
```

This should always return zero rows. A result here indicates the UNIQUE constraint was somehow bypassed.
