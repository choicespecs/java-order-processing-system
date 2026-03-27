# Architecture Decisions

This document records every significant design choice made in the order processing system,
the alternatives that were considered, and the concrete reasons each decision was made.
It is structured as a set of Architecture Decision Records (ADRs).

---

## Table of Contents

1. [ADR-001 — Saga Orchestration over Choreography](#adr-001--saga-orchestration-over-choreography)
2. [ADR-002 — Generic SagaOrchestrator + Order-Specific OrderOrchestrator](#adr-002--generic-sagaorchestrator--order-specific-orderorchestrator)
3. [ADR-003 — OrchestrationContext as a Shared State Carrier](#adr-003--orchestrationcontext-as-a-shared-state-carrier)
4. [ADR-004 — Synchronous Feign Calls over Async Messaging](#adr-004--synchronous-feign-calls-over-async-messaging)
5. [ADR-005 — Redis for Idempotency Storage](#adr-005--redis-for-idempotency-storage)
6. [ADR-006 — PostgreSQL for Order State Persistence](#adr-006--postgresql-for-order-state-persistence)
7. [ADR-007 — Optimistic Locking on OrderState](#adr-007--optimistic-locking-on-orderstate)
8. [ADR-008 — Flyway for Database Migration](#adr-008--flyway-for-database-migration)
9. [ADR-009 — Best-Effort Compensation Strategy](#adr-009--best-effort-compensation-strategy)
10. [ADR-010 — Steps as Stateless Spring Beans](#adr-010--steps-as-stateless-spring-beans)
11. [ADR-011 — BigDecimal for Currency Arithmetic](#adr-011--bigdecimal-for-currency-arithmetic)
12. [ADR-012 — Notification Step Has No Compensation](#adr-012--notification-step-has-no-compensation)
13. [ADR-013 — Idempotency Key Registered Before Saga Starts](#adr-013--idempotency-key-registered-before-saga-starts)
14. [ADR-014 — Constructor Injection for Step Order](#adr-014--constructor-injection-for-step-order)
15. [ADR-015 — Resilience4j for Retry and Circuit Breaking](#adr-015--resilience4j-for-retry-and-circuit-breaking)
16. [ADR-016 — Micrometer + Zipkin for Distributed Tracing](#adr-016--micrometer--zipkin-for-distributed-tracing)
17. [ADR-017 — Standalone Service POMs (No Shared Parent)](#adr-017--standalone-service-poms-no-shared-parent)
18. [ADR-018 — Feign Client DTOs as Inner Static Classes](#adr-018--feign-client-dtos-as-inner-static-classes)
19. [ADR-019 — React Frontend with Polling (not WebSocket)](#adr-019--react-frontend-with-polling-not-websocket)
20. [ADR-020 — Hardcoded USD Currency](#adr-020--hardcoded-usd-currency)

---

## ADR-001 — Saga Orchestration over Choreography

**Status:** Accepted

### Context

An order requires coordinating four external services: inventory, payment, shipping, and
notification. If any service fails, all preceding operations must be rolled back. Two main
patterns exist for distributed transactions without a shared database: **Saga Orchestration**
and **Saga Choreography**.

### Decision

Use the **Orchestration** variant: a dedicated orchestrator service drives each step
explicitly and is the sole decision-maker about whether to proceed or compensate.

### Rationale

| Concern | Orchestration | Choreography |
|---------|--------------|--------------|
| Visibility of flow | Flow is explicit in `OrderOrchestrator.java` — one place to read the entire sequence | Flow is implicit; must trace events across multiple services |
| Debugging failures | Single log stream with `[orderId]` prefixes; clear which step failed | Must correlate events across four separate services |
| Adding a new step | Add a class + one line in `OrderOrchestrator` constructor | Must update every service's event listener schema |
| Cyclic dependency risk | None — orchestrator is the only caller | Services can accidentally create event loops |
| Single point of failure | Orchestrator must be highly available | No single SPOF, but failure scenarios are harder to reason about |
| Learning curve | Familiar to developers who know REST microservices | Requires understanding event-driven patterns |

For a system with a well-defined linear flow (validate → reserve → pay → ship → notify),
orchestration's explicit control flow outweighs its single-point-of-failure drawback.
The orchestrator can be scaled horizontally to mitigate availability concerns.

---

## ADR-002 — Generic SagaOrchestrator + Order-Specific OrderOrchestrator

**Status:** Accepted

### Context

The saga execution logic (loop over steps, compensate in reverse on failure) is identical
regardless of what the steps do. The order-specific concerns (which steps, idempotency,
state persistence) are separate.

### Decision

Split into two classes:

- **`SagaOrchestrator`** — generic engine. Knows only `OrchestrationStep` and
  `OrchestrationContext`. Has no dependency on orders, inventory, or payments.
- **`OrderOrchestrator`** — order-specific entry point. Handles idempotency, state
  persistence, step wiring, and response building.

### Rationale

- **Reusability:** `SagaOrchestrator` can drive any future saga (e.g. a return/refund flow)
  by composing different steps without modifying the engine.
- **Testability:** the engine can be unit-tested with mock steps independently of any
  business logic.
- **Single Responsibility:** `OrderOrchestrator` is responsible for the business rules of
  order processing; `SagaOrchestrator` is responsible for the execution protocol.
- **Readability:** the step sequence is immediately visible in the `OrderOrchestrator`
  constructor, expressed as an ordered `List.of(...)`.

---

## ADR-003 — OrchestrationContext as a Shared State Carrier

**Status:** Accepted

### Context

Steps in the saga produce outputs that later steps consume. For example, `ReserveInventory`
produces a `reservationId` that `ReleaseInventoryCompensation` needs; `CreateShipment`
produces a `trackingNumber` that `SendNotification` uses.

### Decision

Use a mutable `OrchestrationContext` object passed through every step. Steps write results
via `context.setStepResult(key, value)` and read via `context.getStepResultAsString(key)`.

### Rationale

**Alternatives considered:**

1. **Return values from `execute()`** — would require every step to return a `Map<String,Object>`,
   and every caller to manually merge results. Steps that produce nothing would return an
   empty map. Adds noise.

2. **Method parameters** — passing individual IDs as parameters would require the
   `OrchestrationStep` interface to know about every possible output field from every
   other step. Steps become tightly coupled to each other's outputs.

3. **Shared context map (chosen)** — steps only need to know their own keys. A step that
   does not need the `reservationId` simply never calls `getStepResult("reservationId")`.
   Keys are declared as `public static final String` constants on the step class, making
   coupling explicit and refactorable.

**Thread safety:** a fresh `OrchestrationContext` is created per `processOrder()` call.
No locking is needed because each context is used by exactly one thread.

---

## ADR-004 — Synchronous Feign Calls over Async Messaging

**Status:** Accepted (with planned future evolution)

### Context

The orchestrator needs to call four backend services. The two main approaches are:
synchronous HTTP calls (request/response) and asynchronous messaging (publish/subscribe
via a message broker like RabbitMQ or Kafka).

### Decision

Use **synchronous HTTP** via Spring Cloud OpenFeign for all service-to-service calls.
Async messaging is deferred to a future phase (Phase 4).

### Rationale

- **Simplicity:** Feign reduces an HTTP call to a single annotated Java interface. No
  broker infrastructure is needed to run locally.
- **Immediate feedback:** synchronous calls let the orchestrator know immediately whether
  a step succeeded or failed and branch accordingly. With async messaging the orchestrator
  must implement correlation IDs, timeout tracking, and a state machine for each pending
  response.
- **Lower infrastructure cost:** removing Kafka/RabbitMQ from Phase 1 cuts the number
  of Docker containers needed for local development from ~8 to ~6.
- **Appropriate for the current scale:** at low order volume, synchronous calls are fast
  enough. The `WebhookController` stub already exists to handle the async evolution path
  without redesigning the controller layer.

**Known trade-off:** if the payment or shipping service is slow, the HTTP thread is
blocked for the duration of the call. The Resilience4j circuit breaker (ADR-015) limits
the blast radius of slow external services.

---

## ADR-005 — Redis for Idempotency Storage

**Status:** Accepted

### Context

Clients may retry a failed or timed-out `POST /api/orders` request. Without idempotency
protection, each retry would launch a new saga, potentially double-charging the customer.

### Decision

Store `idempotencyKey → orderId` mappings in **Redis** with a 24-hour TTL.

Key format: `idempotency:{callerKey}`

### Rationale

- **TTL support:** Redis has native key expiration. Using PostgreSQL for this would require
  a background cleanup job to expire old keys. Using Redis means the database stays clean
  automatically.
- **Read speed:** idempotency checks happen on every order submission. A Redis read is
  typically sub-millisecond vs. a PostgreSQL query that goes through the connection pool,
  query planner, and disk I/O.
- **Simplicity:** `StringRedisTemplate.opsForValue().get(key)` is two lines of code with
  no schema management.
- **Industry convention:** 24-hour TTL matches common payment processor idempotency
  windows (e.g. Stripe uses 24 hours by default).

**Why not a database column?**
`order_states.idempotency_key` has a `UNIQUE` index and could serve as a secondary
idempotency check. Redis is used first because it avoids a database roundtrip in the
common case (no duplicate). The database column remains as a durable fallback and for
audit purposes.

---

## ADR-006 — PostgreSQL for Order State Persistence

**Status:** Accepted

### Context

Order state (status, step results, failure reason) must survive application restarts and
be queryable by order ID. The choice of persistence technology affects durability guarantees,
query flexibility, and operational complexity.

### Decision

Use **PostgreSQL** as the primary durable store via Spring Data JPA and Flyway migrations.

### Rationale

- **ACID guarantees:** each status transition is wrapped in a `@Transactional` method.
  Partial writes (e.g. status updated but step results not written) are impossible.
- **Optimistic locking (`@Version`):** PostgreSQL's row-level versioning prevents two
  concurrent threads from overwriting each other's state updates (see ADR-007).
- **SQL queryability:** operational queries like "show me all failed orders in the last
  hour" or "count orders by status" are trivial SQL. A document store or Redis would
  require custom aggregation logic.
- **Flyway migration:** schema changes are version-controlled alongside the code. Rolling
  back a bad schema change is a matter of reverting the migration file.
- **Operational familiarity:** PostgreSQL is the most widely deployed open-source RDBMS.
  Ops teams are likely already comfortable with it.

---

## ADR-007 — Optimistic Locking on OrderState

**Status:** Accepted

### Context

If two threads (e.g. from a client retry and the original request) simultaneously reach
the final `persistState()` call for the same order, the second write could overwrite the
first, losing state.

### Decision

Add a `@Version Long version` field to `OrderState`. Hibernate increments this field on
every UPDATE and includes it in the WHERE clause. If two threads read the same version
and both try to write, the second one gets a `StaleObjectStateException` (optimistic
locking failure).

### Rationale

**Optimistic vs. pessimistic locking:**

| | Optimistic | Pessimistic |
|---|---|---|
| Mechanism | `@Version` field + WHERE clause | `SELECT ... FOR UPDATE` |
| Overhead on read | None | Database row lock held |
| Behaviour on conflict | Exception thrown; caller retries | Caller blocks until lock released |
| Appropriate when | Conflicts are rare | Conflicts are common |

Order processing conflicts are rare (each order has a unique ID and the idempotency guard
prevents duplicate sagas). Optimistic locking adds zero overhead on the happy path and
raises an exception only on the rare concurrent-write scenario, which is then surfaced as
an error rather than silently lost data.

---

## ADR-008 — Flyway for Database Migration

**Status:** Accepted

### Context

The `order_states` schema must be created before the application can start. It will also
need to evolve as new columns are added (e.g. a `timeout_at` column for Phase 3).

### Decision

Use **Flyway** with SQL migration files stored at `src/main/resources/db/migration/`.
The application runs migrations at startup via `spring.flyway.enabled: true`.

### Rationale

- **Version control:** migration files are committed alongside the code that depends on
  them. A PR that adds a new column includes both the Java model change and the SQL
  migration, keeping the two in sync.
- **Automated startup:** the schema is always up to date before the application accepts
  traffic. No manual `psql` commands needed after a deployment.
- **Flyway 9 / Spring Boot 3.2:** the `flyway-core` artifact alone is sufficient; the
  `flyway-database-postgresql` module that was split out in Flyway 10 does not exist in
  this version. Attempting to include it causes a missing-artifact build error (see
  CLAUDE.md known issues §5).

---

## ADR-009 — Best-Effort Compensation Strategy

**Status:** Accepted

### Context

When the saga rolls back, each compensation step makes a remote HTTP call (refund payment,
release reservation, cancel shipment). These calls can themselves fail — the payment
gateway could be temporarily unavailable when the refund is attempted.

### Decision

Compensation failures are **logged as errors but do not block other compensations**. Each
compensation is wrapped in an individual try-catch. After all compensations are attempted,
the context status is set to `COMPENSATED` regardless of individual failures.

### Rationale

- **Avoid deadlock:** if a failing compensation blocked the next one, a stuck refund could
  leave the inventory permanently reserved, making the situation worse.
- **Observability over atomicity:** compensation failures are surfaced as structured ERROR
  logs (`[orderId] Compensation 'RefundPayment' failed: ...`) so operations teams can
  identify and manually process them. This is a well-known trade-off in saga implementations.
- **Manual remediation:** the `step_results_json` column in `order_states` always stores
  the IDs (payment ID, reservation ID, shipment ID) so an operations team has everything
  needed to manually trigger a refund or release even if the automated compensation failed.

**Alternative considered:** retry compensation failures automatically. Rejected because
retrying inside the compensation loop risks infinite blocking if the external service is
fully down. A dedicated dead-letter recovery mechanism (Phase 4) is the correct solution.

---

## ADR-010 — Steps as Stateless Spring Beans

**Status:** Accepted

### Context

Steps need access to Feign clients and compensation objects, which are Spring beans.
Steps could either be Spring beans themselves (singleton scope, injected) or be
constructed per-request (with manual wiring).

### Decision

All steps (`ValidateInventoryStep`, `ReserveInventoryStep`, etc.) are annotated
`@Component` and injected into `OrderOrchestrator` as singleton Spring beans.

### Rationale

- **No per-request mutable state on the step class:** all request-specific state lives in
  `OrchestrationContext`, not on the step. Because steps carry no instance state, sharing
  a single instance across all requests is safe.
- **Automatic dependency injection:** Feign clients and compensation objects are injected
  by Spring, eliminating manual wiring code.
- **Easy to extend:** adding a new step means creating a new `@Component` class and
  injecting it into `OrderOrchestrator`. No factory or registry is needed.

---

## ADR-011 — BigDecimal for Currency Arithmetic

**Status:** Accepted

### Context

The order total is computed by summing `unitPrice × quantity` for each line item.
`double` and `float` are binary floating-point types that cannot represent most decimal
fractions exactly (e.g. `0.1 + 0.2 = 0.30000000000000004`).

### Decision

`OrderItem.unitPrice` is typed as `BigDecimal`. The total calculation in
`ProcessPaymentStep` uses `BigDecimal.multiply()` and `BigDecimal.add()`. The payment
request sends the total as `BigDecimal`, which Jackson serialises to a JSON number with
exact decimal representation.

### Rationale

- **Correctness:** financial calculations must be exact. A $0.01 rounding error in the
  customer's favour on a high-volume system represents real revenue loss; in the
  merchant's favour it could trigger regulatory scrutiny.
- **Industry standard:** every major payment SDK (Stripe, PayPal, Adyen) specifies
  amounts either as `BigDecimal` or as integer minor units (cents). Using `BigDecimal`
  keeps the model compatible with both conventions.
- **Performance:** `BigDecimal` arithmetic is slower than `double` but the performance
  difference is negligible for the 1–50 item counts typical of an e-commerce order.

---

## ADR-012 — Notification Step Has No Compensation

**Status:** Accepted

### Context

`SendNotificationStep` is step 5 of 6. If it fails, the saga compensates steps 4, 3, and
2 (cancel shipment, refund payment, release inventory). The question is: should step 5
itself have a compensation that "un-notifies" the customer?

### Decision

No compensation for `SendNotificationStep`. `getCompensation()` returns `null`.

### Rationale

- **Notifications cannot be un-sent:** an email or SMS that has already been delivered to
  the customer cannot be recalled. Attempting to compensate a notification would be
  misleading.
- **At step 5, compensation is extremely unlikely:** by the time notification runs,
  inventory is reserved, payment is charged, and shipment is booked. Only a notification
  service outage could cause step 5 to fail. In that case the order would be rolled back
  for a transient infrastructure failure — a poor user experience.
- **Future path:** for a production system, step 5 should be moved outside the saga
  transaction boundary — publish a notification event to a queue after the saga completes
  rather than calling the notification service synchronously. This makes the notification
  non-critical to the saga outcome. This is tracked in Phase 4.

---

## ADR-013 — Idempotency Key Registered Before Saga Starts

**Status:** Accepted

### Context

There is a window between "check if key exists" and "start the saga" where a concurrent
duplicate request could pass the check and launch a second saga. The question is: when
should the key be written to Redis?

### Decision

Register the idempotency key in Redis **before** calling `sagaOrchestrator.executeSaga()`.

```java
idempotencyService.register(request.getIdempotencyKey(), orderId); // ← registered first
sagaOrchestrator.executeSaga(steps, context);                       // ← saga runs after
```

### Rationale

- **Closes the race window:** any concurrent request arriving milliseconds later with the
  same key will see the Redis entry immediately and return the existing order rather than
  starting a competing saga.
- **Accepted trade-off:** if the saga fails, the key still exists in Redis for 24 hours.
  A client retry with the same key will get the existing (failed) order response rather
  than being allowed to submit a new order. Clients should check the order status before
  deciding whether to resubmit with a new key. This is consistent with how Stripe and
  other payment APIs handle idempotency.

---

## ADR-014 — Constructor Injection for Step Order

**Status:** Accepted

### Context

`OrderOrchestrator` must wire six steps in a specific order. The options are:
field injection (`@Autowired`), setter injection, or constructor injection.

### Decision

Use **constructor injection** for all dependencies in `OrderOrchestrator`. The step list
is built as `List.of(...)` inside the constructor body.

```java
this.steps = List.of(
    validateInventoryStep,
    reserveInventoryStep,
    processPaymentStep,
    createShipmentStep,
    sendNotificationStep,
    completeOrderStep
);
```

### Rationale

- **Step order is explicit:** the sequence is visible in a single place — the constructor
  body. With field injection, steps would be injected as individual fields and assembled
  elsewhere, making the order harder to find.
- **Immutability:** `List.of()` returns an unmodifiable list. No code can accidentally
  insert, remove, or reorder steps at runtime.
- **Testability:** the constructor can be called directly in a unit test with mock steps,
  without a Spring context.
- **Spring best practice:** constructor injection is Spring's recommended approach for
  mandatory dependencies as it makes the dependency graph explicit and enables
  `final` fields.

---

## ADR-015 — Resilience4j for Retry and Circuit Breaking

**Status:** Accepted (partially applied)

### Context

Remote HTTP calls to backend services can fail transiently (network blip, service
restart). Without retry, a single transient failure fails the entire saga. Without circuit
breaking, a permanently down service causes every order to time out and exhaust threads.

### Decision

Use **Resilience4j** configured via `application.yml`:

```yaml
resilience4j:
  retry:
    instances:
      orderProcessing:
        max-attempts: 3
        wait-duration: 500ms
        exponential-backoff-multiplier: 2
        retry-exceptions:
          - feign.FeignException.ServiceUnavailable
          - java.net.ConnectException
  circuitbreaker:
    instances:
      inventoryService:
        sliding-window-size: 10
        failure-rate-threshold: 50
        wait-duration-in-open-state: 10s
      paymentService: ...
      shippingService: ...
```

`RetryService` provides a programmatic API for wrapping calls. Circuit breaker annotations
on Feign client methods are a Phase 3 enhancement.

### Rationale

- **Resilience4j over Spring Retry:** Resilience4j supports both retry and circuit breaker
  as first-class concepts, is actively maintained, and integrates with Micrometer for
  metrics. Spring Retry handles retries but has no native circuit breaker.
- **Exponential backoff:** doubling the wait time between attempts (500ms → 1s → 2s)
  reduces thundering-herd pressure on a recovering service.
- **Selective retry:** only `ServiceUnavailable` (503) and connection errors trigger
  retries. Business-logic failures (422 from payment declined) are not retried — they
  represent a definitive failure that retrying would not fix.
- **Circuit breaker:** after 50% of the last 10 calls to a service fail, the circuit
  opens for 10 seconds. Subsequent calls fail fast without waiting for a timeout,
  preserving threads for other work.

---

## ADR-016 — Micrometer + Zipkin for Distributed Tracing

**Status:** Accepted

### Context

A single order submission spawns up to eight external HTTP calls (six forward calls, up
to three compensation calls). Without distributed tracing, correlating logs across the
orchestrator and four backend services for a single order is extremely difficult.

### Decision

Use **Micrometer Tracing** (the Spring Boot 3 observability abstraction) with the
**Brave** bridge and **Zipkin** as the trace collector. All trace data is exported to
Zipkin at `{ZIPKIN_URL}/api/v2/spans`. Sampling is set to 100% (`probability: 1.0`).

### Rationale

- **Micrometer Tracing:** Spring Boot 3 unified its observability layer under Micrometer.
  Using the Micrometer abstraction (rather than importing Brave directly) means the
  tracer implementation can be swapped to OpenTelemetry or Jaeger by changing a
  dependency, not the code.
- **Zipkin:** a simple, self-contained trace server with a web UI. Runs as a single
  Docker image with no external dependencies — suitable for local development.
- **100% sampling:** all traces are exported in development to maximise debugging value.
  In production this would be lowered (e.g. 10%) to reduce network and storage overhead.
- **Feign auto-instrumentation:** Micrometer automatically instruments Feign clients.
  Every service-to-service call inherits the trace context from the orchestrator,
  so all spans for a single order share the same trace ID.

---

## ADR-017 — Standalone Service POMs (No Shared Parent)

**Status:** Accepted

### Context

Maven supports a parent POM that declares shared dependency versions for all child
modules. The root `pom.xml` lists all five services as modules. However, Docker builds
each service independently (only the service's own source is copied into the container).

### Decision

Each service's `pom.xml` declares `spring-boot-starter-parent` directly as its parent
rather than the root aggregator POM. The root POM exists only as a convenient build
aggregator for local `mvn install` — it is not the parent of any service.

### Rationale

This decision was forced by a real error encountered during development:

```
Child module /app/orchestrator-service of /app/pom.xml does not exist
```

When Docker builds the `orchestrator-service` image it only copies
`orchestrator-service/src/` and `orchestrator-service/pom.xml` into the container. If the
service's POM declares the root aggregator as its parent, Maven tries to validate all
sibling modules during the build — but they don't exist in the container. The build fails.

Making each service a standalone Spring Boot project (parent: `spring-boot-starter-parent`)
allows Docker to build each service independently without needing the entire monorepo
present. This is documented in CLAUDE.md known issues §4.

---

## ADR-018 — Feign Client DTOs as Inner Static Classes

**Status:** Accepted

### Context

The orchestrator calls four external services. Each call has its own request and response
shapes (e.g. `ValidationRequest`, `PaymentResponse`). These DTOs could be:
- Shared library classes
- Top-level classes in the `model` package
- Inner static classes on the Feign client interface

### Decision

Declare DTOs as **inner static classes** on the Feign client interface they belong to.

```java
@FeignClient(name = "inventory-service", url = "...")
public interface InventoryServiceClient {
    @PostMapping("/inventory/validate")
    ValidationResponse validateInventory(@RequestBody ValidationRequest request);

    @Data static class ValidationRequest { ... }
    @Data static class ValidationResponse { ... }
}
```

### Rationale

- **Co-location:** the request and response shapes are physically adjacent to the method
  that uses them. Adding or changing an endpoint means editing one file.
- **No shared model dependency:** the orchestrator has no compile-time dependency on the
  backend services' model packages. Each service can change its internal model freely;
  only the Feign client interface needs updating.
- **Avoids package pollution:** the `model` package stays focused on the orchestrator's
  own domain objects (`OrderRequest`, `OrderResponse`, `OrderState`). It does not grow
  with DTOs for every external API.
- **Discoverability:** a developer reading `InventoryServiceClient` sees the complete
  contract for the inventory service in one file.

---

## ADR-019 — React Frontend with Polling (not WebSocket)

**Status:** Accepted (polling is temporary)

### Context

After placing an order, the customer needs to see the result. Because the saga is
synchronous and the HTTP response already contains the terminal status, the frontend could
simply display the response. However, for demonstration purposes, a polling-based status
display is included.

### Decision

The React frontend polls `GET /api/orders/{orderId}` every **2 seconds** until it receives
a terminal status (`COMPLETED`, `FAILED`, or `COMPENSATED`).

### Rationale

- **Simplicity:** HTTP polling requires no additional infrastructure (no WebSocket server,
  no SSE endpoint). The same REST endpoint used for status queries serves both purposes.
- **Stateless server:** the orchestrator does not need to maintain a connection per
  connected client. Any orchestrator instance can handle any poll request.
- **Temporary design:** 2-second polling is a known Phase 4 limitation. The `WebhookController`
  stub and the `OrderStatus` component are designed to be replaced with WebSocket or
  Server-Sent Events without changing the server's REST API.

**Known trade-off:** polling at 2-second intervals creates unnecessary load when the
saga completes in under a second (common on the happy path). This is acceptable for a
development/demo environment.

---

## ADR-020 — Hardcoded USD Currency

**Status:** Accepted (known limitation)

### Context

The payment request requires a currency code. The `OrderRequest` model does not include
a currency field. `ProcessPaymentStep` must supply a currency when calling the payment
service.

### Decision

Hardcode `"USD"` as the currency in `ProcessPaymentStep`:

```java
var request = new PaymentServiceClient.PaymentRequest(
    context.getOrderId(),
    context.getOrderRequest().getCustomerId(),
    total,
    "USD"  // Currency is hardcoded; extend via OrderRequest if needed
);
```

### Rationale

- **Scope:** the system is a demonstration of the saga pattern, not a production payment
  platform. Multi-currency support is a business requirement that belongs in a later
  iteration.
- **Explicit acknowledgement:** the inline comment flags this as a known hardcoded value,
  making it easy to find and extend. The extension path is clear: add a `currency` field
  to `OrderRequest`, annotate it with `@NotBlank`, and pass it through to `ProcessPaymentStep`.
- **No impact on saga correctness:** the mock payment service accepts any currency string.
  The saga pattern itself is unaffected by this simplification.
