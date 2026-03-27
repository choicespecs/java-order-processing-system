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
