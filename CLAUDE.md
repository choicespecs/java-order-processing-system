# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

# Order Processing Orchestrator Service

## Project Overview
Build a distributed order processing system with an orchestrator service that coordinates multiple backend services using the Saga pattern. The orchestrator manages the entire order lifecycle from validation to fulfillment.

## Tech Stack
- **Java 17+** with Spring Boot 3.x
- **Spring Cloud OpenFeign** for service-to-service communication
- **Redis** for distributed state management and idempotency
- **PostgreSQL** for orchestrator's own state tracking
- **RabbitMQ/Kafka** for async event handling (optional)
- **React** for frontend (Thymeleaf as an alternative if SSR is preferred)
- **Docker Compose** for local development

## Project Structure
```
java-order-processing-system/
├── orchestrator-service/
│   ├── src/main/java/com/example/orchestrator/
│   │   ├── OrchestratorApplication.java
│   │   ├── controller/
│   │   │   ├── OrderController.java
│   │   │   └── WebhookController.java
│   │   ├── orchestrator/
│   │   │   ├── OrderOrchestrator.java
│   │   │   ├── OrchestrationContext.java
│   │   │   ├── OrchestrationStep.java (interface)
│   │   │   └── SagaOrchestrator.java
│   │   ├── steps/
│   │   │   ├── ValidateInventoryStep.java
│   │   │   ├── ReserveInventoryStep.java
│   │   │   ├── ProcessPaymentStep.java
│   │   │   ├── CreateShipmentStep.java
│   │   │   ├── SendNotificationStep.java
│   │   │   └── CompleteOrderStep.java
│   │   ├── compensations/
│   │   │   ├── CompensationStep.java (interface)
│   │   │   ├── ReleaseInventoryCompensation.java
│   │   │   ├── RefundPaymentCompensation.java
│   │   │   └── CancelShipmentCompensation.java
│   │   ├── client/
│   │   │   ├── InventoryServiceClient.java
│   │   │   ├── PaymentServiceClient.java
│   │   │   ├── ShippingServiceClient.java
│   │   │   └── NotificationServiceClient.java
│   │   ├── model/
│   │   │   ├── OrderRequest.java
│   │   │   ├── OrderState.java
│   │   │   ├── OrderStatus.java
│   │   │   └── OrderResponse.java
│   │   ├── repository/
│   │   │   └── OrderStateRepository.java
│   │   ├── service/
│   │   │   ├── IdempotencyService.java
│   │   │   └── RetryService.java
│   │   └── exception/
│   │       └── OrchestrationException.java
│   └── src/main/resources/
│       ├── application.yml
│       └── db/migration/
│           └── V1__create_order_state_table.sql
├── mock-backend-services/
│   ├── inventory-service/
│   ├── payment-service/
│   ├── shipping-service/
│   └── notification-service/
├── frontend/
│   └── src/
│       ├── App.js
│       └── components/
│           ├── OrderForm.js
│           └── OrderStatus.js
├── docker-compose.yml
└── README.md
```

## Subdirectory context files

Each major subdirectory has its own `CLAUDE.md` with detailed implementation notes:
- [`orchestrator-service/CLAUDE.md`](orchestrator-service/CLAUDE.md) — package layout, saga design, how to add steps
- [`mock-backend-services/CLAUDE.md`](mock-backend-services/CLAUDE.md) — endpoints, failure simulation, adding new services
- [`frontend/CLAUDE.md`](frontend/CLAUDE.md) — component structure, polling behaviour, dev/prod proxy

## Port reference

| Service              | Host port | Container port | Notes                                              |
|----------------------|-----------|----------------|----------------------------------------------------|
| orchestrator-service | 8080      | 8080           |                                                    |
| frontend             | 3000      | 80             | Nginx in production build                          |
| PostgreSQL           | **5433**  | 5432           | Host port 5433 avoids conflict with local Homebrew |
| Redis                | 6379      | 6379           |                                                    |
| Zipkin               | 9411      | 9411           | UI at `http://localhost:9411/zipkin/`              |
| inventory-service    | 8081      | 8081           |                                                    |
| payment-service      | 8082      | 8082           |                                                    |
| shipping-service     | 8083      | 8083           |                                                    |
| notification-service | 8084      | 8084           |                                                    |

## Database connection (DataGrip / DBeaver)

| Field    | Value          |
|----------|----------------|
| Host     | `localhost`    |
| Port     | `5433`         |
| Database | `orchestrator` |
| User     | `postgres`     |
| Password | `postgres`     |

See `docs/database-client-setup.md` for full setup steps and useful queries.

## Distributed tracing (Zipkin + Micrometer)

- Stack: Micrometer Tracing → Brave bridge → Zipkin reporter
- Sampling: 100% (`management.tracing.sampling.probability: 1.0`) — reduce to `0.1` in production
- Zipkin endpoint configured via `ZIPKIN_URL` env var (default `http://localhost:9411`)
- UI default lookback: **24 hours** (`ZIPKIN_UI_DEFAULT_LOOKBACK: 86400000` in `docker-compose.yml`)
- Span name for the main order endpoint: `http post /api/orders`
- Feign calls to backend services are auto-instrumented as child spans
- Verify spans are arriving: `curl "http://localhost:9411/api/v2/services"` → should return `["orchestrator-service"]`

See `docs/zipkin-micrometer-tracing.md` for full tracing documentation.

## Documentation index

| File                                    | Contents                                                        |
|-----------------------------------------|-----------------------------------------------------------------|
| `docs/zipkin-micrometer-tracing.md`     | Tracing setup, span names, custom spans, log correlation        |
| `docs/database-client-setup.md`         | DataGrip/DBeaver connection, schema reference, useful queries   |
| `docs/database-flow.md`                 | Write flow, status transitions, idempotency, optimistic locking |
| `docs/orchestration-flow.md`            | Saga step sequence and compensation flow                        |
| `docs/architecture-decisions.md`        | Key design decisions and trade-offs                             |
| `docs/api-test-calls.md`                | Example curl commands for all endpoints                         |
| `docs/redis-guide.md`                   | Redis connection, key structure, redis-cli commands, idempotency testing |

## Running locally

```bash
# Start all infrastructure + services
podman compose up

# Or run orchestrator locally against Docker infrastructure
podman compose up postgres redis zipkin inventory-service payment-service shipping-service notification-service
cd orchestrator-service && mvn spring-boot:run

# Frontend dev server (proxies to localhost:8080)
cd frontend && npm install && npm start
```

### Development Phases

#### Phase 1: Core Orchestrator — COMPLETE
- [x] Spring Boot multi-module Maven project (`pom.xml`, `orchestrator-service/pom.xml`)
- [x] `OrchestrationStep` / `CompensationStep` interfaces
- [x] `SagaOrchestrator` generic engine (execute + compensate in reverse)
- [x] `OrderOrchestrator` wiring all six steps
- [x] Mock backend services (inventory, payment, shipping, notification) with configurable failure rates
- [x] `OrderController` REST API + `WebhookController` stub
- [x] `OrchestratorApplication` with `@EnableFeignClients`

#### Phase 2: Saga Pattern — COMPLETE
- [x] Compensation steps: `ReleaseInventoryCompensation`, `RefundPaymentCompensation`, `CancelShipmentCompensation`
- [x] `RetryService` using Resilience4j `RetryRegistry` (configured in `application.yml`)
- [x] `OrderState` JPA entity with Flyway migration (`V1__create_order_state_table.sql`)
- [x] `OrderStateRepository` persists status and step results after each saga run
- [ ] Timeout handling (not yet implemented)

#### Phase 3: Reliability Features — PARTIAL
- [x] `IdempotencyService` — Redis-backed with 24-hour TTL
- [x] Micrometer Tracing / Zipkin (configured in `application.yml`)
- [x] Resilience4j circuit breakers configured in `application.yml` (not yet applied to Feign calls)
- [ ] Circuit breaker annotations on Feign client methods
- [ ] Prometheus metrics endpoint wired up
- [ ] Dead-letter / failed-orchestration recovery

#### Phase 4: Frontend & Integration — PARTIAL
- [x] React frontend (`OrderForm`, `OrderStatus` with 2-second polling)
- [x] `docker-compose.yml` with all services, PostgreSQL, Redis, Zipkin
- [x] Nginx production build with `/api/` proxy
- [ ] Real-time updates via WebSocket/SSE (replace polling)
- [ ] Admin dashboard for failed orchestrations
- [ ] Integration tests

---

## Known issues & fixes (runtime history)

These are real errors hit during setup. Read before making changes to Docker, pom.xml, or frontend config.

### 1. React build missing `index.js`
**Error:** `Could not find a required file. Name: index.js`
**Cause:** `react-scripts` requires `src/index.js` as the entry point; it is not auto-generated.
**Fix:** Created `frontend/src/index.js` with `ReactDOM.createRoot(...).render(<App />)`.

### 2. Maven image has no ARM64 variant (`-alpine`)
**Error:** `no image found in image index for architecture "arm64", variant "v8", OS "linux"` on `maven:3.9-eclipse-temurin-17-alpine`
**Cause:** The `-alpine` tag of the Maven image is AMD64-only. Running on Apple Silicon (M-series).
**Fix:** Use `maven:3.9-eclipse-temurin-17` (Debian-based, multi-arch) for the build stage in all Dockerfiles.

### 3. JRE image has no ARM64 variant (`-alpine`)
**Error:** Same ARM64 error on `eclipse-temurin:17-jre-alpine`
**Cause:** Alpine JRE image for Temurin 17 has no ARM64 build.
**Fix:** Use `eclipse-temurin:17-jre-jammy` (Ubuntu Jammy, multi-arch) as the runtime stage in all Dockerfiles.

### 4. Multi-module Maven pom breaks Docker builds
**Error:** `Child module /app/orchestrator-service of /app/pom.xml does not exist`
**Cause:** Each service Dockerfile only copied its own `src/`, but the root `pom.xml` lists all sibling modules. Maven's `-am` flag validates all declared modules exist.
**Fix:** Made each service's `pom.xml` standalone by using `spring-boot-starter-parent` directly (removing the root aggregator as parent). Each service now builds independently in Docker without needing the root pom or siblings.

### 5. `flyway-database-postgresql` is a Flyway 10+ artifact
**Error:** `'dependencies.dependency.version' for org.flywaydb:flyway-database-postgresql:jar is missing`
**Cause:** This artifact was introduced in Flyway 10 when database dialects were split into separate modules. Spring Boot 3.2 ships with Flyway 9 where PostgreSQL support is built into `flyway-core`.
**Fix:** Removed `flyway-database-postgresql` from `orchestrator-service/pom.xml`. `flyway-core` alone is sufficient.

### 6. `jakarta.validation` not on classpath
**Error:** `package jakarta.validation.constraints does not exist`
**Cause:** Unlike Spring Boot 2.x, Spring Boot 3.x does not pull in Bean Validation transitively through `spring-boot-starter-web`.
**Fix:** Added `spring-boot-starter-validation` as an explicit dependency in `orchestrator-service/pom.xml`.

### 7. No root endpoint returns 404
**Symptom:** Visiting `http://localhost:8080/` returns Whitelabel 404 error page.
**Cause:** The orchestrator has no mapping at `/`; all routes are under `/api/orders`.
**Fix:** Added `RootController.java` with a `GET /` endpoint that returns service name, status, and available endpoint paths.

### 8. React dev server `allowedHosts[0] should be a non-empty string`
**Error:** `Invalid options object. Dev Server has been initialized using an options object that does not match the API schema. - options.allowedHosts[0] should be a non-empty string.`
**Cause:** Known bug in `react-scripts@5.0.1` — under certain Node/OS environments it passes an empty string into webpack-dev-server's `allowedHosts` array.
**Fix:** Added `frontend/.env` with `HOST=localhost`, `PORT=3000`, and `DANGEROUSLY_DISABLE_HOST_CHECK=true`.

### 9. `OrderStatus` polling creates 8000+ API requests
**Symptom:** `GET /api/orders/:id` is called thousands of times in a session instead of once every 2 seconds.
**Cause:** `order` state was listed in the `useEffect` dependency array in `OrderStatus.js`. Every API response updated `order` state → effect re-ran → immediate new `fetchStatus()` call + a brand-new `setInterval` was created. This cascaded into near-continuous requests.
**Fix:** Removed `order` from the `useEffect` dependency array so the effect only runs once per `orderId`. Introduced a `statusRef` (via `useRef`) to track the latest status inside the interval closure without creating a state dependency. Also increased the poll interval from 2 s to 5 s.

### 10. `OrderStatus` still fires repeated GET calls after fix #9
**Symptom:** Repeated `GET /api/orders/:id` calls logged at `OrderStatus.js:26` even after removing `order` from `useEffect` deps.
**Cause:** Using `useCallback` + `useEffect([fetchStatus])` is fragile — any re-render can destabilize the `useCallback` reference, causing the effect to re-run and spawn a new interval.
**Fix:** Removed `useCallback` entirely. Fetch logic now lives directly inside the `useEffect` with `[orderId]` as the only dependency. Added a `cancelled` flag to prevent state updates on unmounted components. Effect now runs exactly once per `orderId`.

### 11. `OrderStatus` still creates 13000 GET calls despite fix #10
**Symptom:** A single POST triggers 13000+ `GET /api/orders/:id` calls (different orderId from the POST, suggesting a prior order's polling never stopped).
**Cause:** `setInterval` can accumulate or leak across renders/closures in subtle ways — if the cleanup doesn't fire reliably or multiple effect runs overlap, intervals pile up into a tight loop.
**Fix:** Removed all polling from `OrderStatus`. The `POST /api/orders` saga runs synchronously server-side and returns the terminal status in the response body. `OrderForm` now passes the full `OrderResponse` to `App`, which passes it as a prop to `OrderStatus`. `OrderStatus` is a pure display component with no fetching or effects. Zero GET requests are made after submit.

### 12. Zipkin UI returns no traces despite spans being sent
**Symptom:** Querying Zipkin UI by `serviceName=orchestrator-service` and `spanName=http post /api/orders` returns nothing.
**Cause (a):** The Zipkin UI default lookback is 15 minutes. If traces were captured earlier in the session the query window doesn't cover them.
**Fix (a):** Set `ZIPKIN_UI_DEFAULT_LOOKBACK: 86400000` (24 h in ms) on the `zipkin` service in `docker-compose.yml`. Recreate the container with `podman compose down && podman compose up -d`.
**Cause (b):** `/zipkin/api/v2/services` returned empty because it was queried before any orders were submitted and before Zipkin had received any spans. Zipkin only lists services that have sent at least one span.
**Fix (b):** Submit an order first, then query. The API endpoint `GET /api/v2/services` (no `/zipkin/` prefix) is canonical; both paths work on `openzipkin/zipkin:3.6.0`.
**Diagnosis command:** `curl "http://localhost:9411/api/v2/traces?serviceName=orchestrator-service&limit=5"` — if this returns data but the UI shows nothing, the issue is the lookback window.

### 14. Zipkin shows only the POST span — no child spans for Feign calls
**Symptom:** Zipkin traces contain only the top-level `http post /api/orders` span; no child spans appear for inventory, payment, shipping, or notification service calls.
**Cause:** `feign-micrometer` was absent from `orchestrator-service/pom.xml`. Without it, Spring Cloud OpenFeign has no `MicrometerCapability`, so Feign calls execute outside any `Observation` — no child spans are created and no `X-B3-*` propagation headers are injected into outgoing requests.
**Fix:** Added `io.github.openfeign:feign-micrometer` (version managed by Spring Cloud BOM) to `orchestrator-service/pom.xml`.

### 15. Frontend dev server `ECONNREFUSED ::1:8080`
**Error:** `connect ECONNREFUSED ::1:8080` when the React dev server proxies `/api/*` to the orchestrator.
**Cause:** Node.js v17+ changed DNS resolution so that `localhost` resolves to `::1` (IPv6) per the WHATWG spec. Spring Boot's embedded Tomcat binds to `0.0.0.0` (IPv4 wildcard) by default, so `::1:8080` is refused.
**Fix:** Changed `"proxy"` in `frontend/package.json` from `http://localhost:8080` to `http://127.0.0.1:8080`. Also changed `HOST=localhost` to `HOST=127.0.0.1` in `frontend/.env` so the dev server itself binds IPv4.

### 16. Zipkin / orchestrator startup race — services fail to initialize
**Symptom:** Orchestrator logs Brave reporter `ECONNREFUSED` on startup; frontend Nginx returns 502 immediately after `podman compose up` because the orchestrator is not yet ready.
**Cause (a):** Zipkin (`openzipkin/zipkin`) is a JVM service that takes 15–30 s to become ready. The orchestrator had no `depends_on` entry for Zipkin, so the Brave span reporter started firing against an unavailable endpoint.
**Cause (b):** The orchestrator had no healthcheck, so the frontend container's `depends_on: orchestrator-service` resolved as `service_started` (process launched) rather than `service_healthy` (Spring Boot fully up). Nginx began proxying before Flyway migrations and context refresh completed.
**Fix:** Added `healthcheck` to `zipkin` (`wget /health`, 30 s start period). Added `healthcheck` to `orchestrator-service` (`wget /actuator/health`, 60 s start period). Added `zipkin: condition: service_healthy` to orchestrator's `depends_on`. Changed frontend `depends_on` to `condition: service_healthy` on the orchestrator.
**Restart required:** `podman compose down && podman compose up --build`

### 17. Zipkin shows only the orchestrator span — no backend service spans
**Symptom:** Zipkin traces show `orchestrator-service: http post /api/orders` but no child spans for inventory, payment, shipping, or notification service calls.
**Cause:** The four mock backend services had no tracing dependencies (`spring-boot-starter-actuator`, `micrometer-tracing-bridge-brave`, `zipkin-reporter-brave`) and no Zipkin configuration in `application.yml`. They accepted incoming requests carrying B3 propagation headers but did not create or report server-side spans.
**Fix:** Added the three tracing dependencies to each backend service's `pom.xml`. Added `management.tracing.sampling.probability: 1.0` and `management.zipkin.tracing.endpoint` (via `${ZIPKIN_URL}`) to each `application.yml`. Added `ZIPKIN_URL: http://zipkin:9411` and `depends_on: zipkin: condition: service_healthy` to each service in `docker-compose.yml`.

### 18. `FeignTracingConfig` defaultConfiguration also fails to produce child spans
**Symptom:** Even after adding `feign-micrometer` and registering `MicrometerObservationCapability` explicitly via `@EnableFeignClients(defaultConfiguration = FeignTracingConfig.class)`, Zipkin still shows only the single `http post /api/orders` span with no Feign child spans.
**Cause:** The `MicrometerObservationCapability` mechanism in Spring Cloud OpenFeign is unreliable — it depends on `@ConditionalOnBean(ObservationRegistry.class)` resolving correctly and on `FeignClientFactoryBean.configureUsingConfiguration` finding the capability in the child context. Even with the explicit `defaultConfiguration` approach this silently failed in testing. Additionally, `MicrometerObservationCapability` wraps the `Client` but Feign's `Request` is immutable at that point, so B3 propagation headers are never injected into outgoing requests — backend services start new root traces instead of child spans.
**Fix (definitive):** Two-part fix applied together:
1. **`SagaOrchestrator`** — injected `ObservationRegistry` (already working, proven by the HTTP server span) and wrapped each step's `execute()` call in `Observation.createNotStarted(step.getName(), observationRegistry).start()` with `openScope()`. This creates a named child span per saga step (`ValidateInventory`, `ReserveInventory`, etc.) under the parent HTTP span, directly using the registry rather than relying on Feign's capability chain.
2. **`TracingConfiguration.java`** — a `@Configuration` class with a `RequestInterceptor` bean that uses `brave.Tracing` (auto-configured by Spring Boot) to inject B3 headers (`X-B3-TraceId`, `X-B3-SpanId`, `X-B3-Sampled`) into every Feign `RequestTemplate` before it is sent. Spring Cloud OpenFeign picks up all `RequestInterceptor` beans from the main context automatically. Backend services (now with Micrometer Tracing) read these headers and create their server spans as children of the current orchestrator step span.
**Result:** Zipkin shows the full trace: `http post /api/orders` → `ValidateInventory` → `inventory-service: post /inventory/validate` → `ReserveInventory` → `inventory-service: post /inventory/reserve` → `ProcessPayment` → `payment-service: post /payments/process` → etc.

### 19. Stale Docker container masks code changes — rebuilding required after every Java change
**Symptom:** Code is changed (new `@Bean`, new class, modified logic) but Zipkin / runtime behaviour is identical to before the change. Container startup timestamp in logs predates the code edit.
**Cause:** Docker/Podman caches built images. If `podman compose up` is run without `--build`, or if only some services are rebuilt, the running container continues to use the old compiled JAR. Java code changes are invisible until the image is rebuilt.
**Fix:** After any Java source or `pom.xml` change, always rebuild the affected service before testing:
```bash
podman compose up --build orchestrator-service -d   # rebuild one service
podman compose down && podman compose up --build    # rebuild everything (use after docker-compose.yml changes)
```
**Diagnosis:** `podman compose logs --tail=5 <service>` — compare the startup timestamp against when the code was last edited. If the container started before the edit, it is stale.

### 13. DataGrip/DBeaver: `role "postgres" does not exist`
**Error:** `[28000] FATAL: role "postgres" does not exist` when connecting to `localhost:5432`.
**Cause:** A local Homebrew PostgreSQL instance (process `postgres`, PID owned by the current user) is already bound to `localhost:5432`. DataGrip connects to this local instance instead of the Docker container. The local Homebrew install uses the OS username as the superuser, not `postgres`.
**Fix:** Changed the Docker postgres port mapping from `5432:5432` to `5433:5432` in `docker-compose.yml` so the container is reachable on `localhost:5433`. Updated `application.yml` default `DB_PORT` from `5432` to `5433` for `mvn spring-boot:run`. Connect DataGrip/DBeaver to `localhost:5433`.
**Note:** Container-to-container connections (orchestrator → postgres within Docker) use the internal service name `postgres:5432` and are unaffected by the host port change.
**Restart required:** `podman compose down && podman compose up -d` (cannot use `--force-recreate` on postgres alone while dependent containers are running).
