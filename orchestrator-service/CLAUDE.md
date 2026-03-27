# orchestrator-service

Spring Boot 3.2 service that owns the order lifecycle. Entry point: `OrchestratorApplication.java`.

## Package layout

| Package | Purpose |
|---|---|
| `controller` | REST API — `OrderController` (CRUD) and `WebhookController` (async callbacks) |
| `orchestrator` | Core saga engine — `SagaOrchestrator` (generic), `OrderOrchestrator` (order-specific entry point), `OrchestrationContext` (shared state), `OrchestrationStep` (interface) |
| `steps` | One `@Component` per forward step: Validate → Reserve → Payment → Shipment → Notification → Complete |
| `compensations` | One `@Component` per rollback: Release inventory / Refund payment / Cancel shipment. Interface: `CompensationStep` |
| `client` | Feign clients for each backend service. DTOs are inner static classes on each client interface |
| `model` | `OrderRequest`, `OrderResponse`, `OrderState` (JPA entity), `OrderItem`, `OrderStatus` (enum) |
| `repository` | `OrderStateRepository` — Spring Data JPA, queries by idempotency key and status |
| `service` | `IdempotencyService` (Redis, 24-hour TTL), `RetryService` (Resilience4j programmatic API) |
| `exception` | `OrchestrationException` — carries `orderId` and `stepName` for structured logging |

## Key design decisions

- **SagaOrchestrator** is a generic execution engine. It runs `execute()` on each step in order; on failure it calls `compensate()` in reverse. Compensation failures are logged but not re-thrown (best-effort).
- **OrderOrchestrator** wires the concrete steps, handles idempotency check/register, persists `OrderState` before and after saga execution.
- **Steps are Spring beans** — no mutable per-request state lives on the step class. All shared state travels through `OrchestrationContext`.
- `getCompensation()` returns `null` for steps with no side effects (`ValidateInventory`, `SendNotification`, `CompleteOrder`).

## Adding a new step

1. Create `steps/MyNewStep.java` implementing `OrchestrationStep`.
2. If reversible, create `compensations/MyNewCompensation.java` implementing `CompensationStep` and inject it into the step.
3. Inject `MyNewStep` into `OrderOrchestrator` and add it to the `steps` list in the correct position.

## Configuration

All service URLs, DB credentials, and Redis host are externalised via environment variables with localhost defaults — see `application.yml`. Resilience4j retry and circuit-breaker instances are also configured there.

## Ports

| Service | Port |
|---|---|
| orchestrator-service | 8080 |
| PostgreSQL | 5432 |
| Redis | 6379 |
| Zipkin | 9411 |

## Database

Flyway migration at `db/migration/V1__create_order_state_table.sql` creates `order_states`.
`OrderState` uses optimistic locking (`@Version`) to prevent concurrent updates to the same order.
