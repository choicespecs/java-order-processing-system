# Order Processing System

A distributed order processing system built on the **Saga orchestration pattern**. A central orchestrator service coordinates four independent backend services to take an order from submission through inventory, payment, shipping, and notification — with full compensation (rollback) on any failure.

---

## Architecture

```
┌─────────────────────────────────────────────────────────────────┐
│                         Client / Browser                        │
│                    React Frontend :3000                         │
└────────────────────────────┬────────────────────────────────────┘
                             │ HTTP /api/*
                             ▼
┌─────────────────────────────────────────────────────────────────┐
│                   Orchestrator Service :8080                    │
│                                                                 │
│  OrderController → OrderOrchestrator → SagaOrchestrator        │
│                                                                 │
│  Steps (in order):                                              │
│    1. ValidateInventory   → no compensation                     │
│    2. ReserveInventory    → ReleaseInventoryCompensation        │
│    3. ProcessPayment      → RefundPaymentCompensation           │
│    4. CreateShipment      → CancelShipmentCompensation          │
│    5. SendNotification    → no compensation                     │
│    6. CompleteOrder       → no compensation                     │
│                                                                 │
│  ┌─────────────┐   ┌───────┐                                   │
│  │ PostgreSQL  │   │ Redis │                                    │
│  │ OrderState  │   │ Idem- │                                    │
│  │ persistence │   │ potency│                                   │
│  └─────────────┘   └───────┘                                   │
└───┬──────────┬──────────┬──────────┬──────────────────────────-┘
    │          │          │          │   OpenFeign HTTP calls
    ▼          ▼          ▼          ▼
:8081       :8082       :8083      :8084
Inventory  Payment    Shipping  Notification
Service    Service    Service    Service
(mock)     (mock)     (mock)     (mock)
```

### Saga flow

```
Client
  │
  ▼
POST /api/orders
  │
  ├─► Check idempotency key (Redis)
  ├─► Persist OrderState = PENDING (PostgreSQL)
  │
  ├─► ValidateInventory   ──fail──► throw (no compensation needed)
  ├─► ReserveInventory    ──fail──► ReleaseInventory
  ├─► ProcessPayment      ──fail──► ReleaseInventory → RefundPayment
  ├─► CreateShipment      ──fail──► ReleaseInventory → RefundPayment → CancelShipment
  ├─► SendNotification    ──fail──► (compensations above, notification is fire-and-forget)
  └─► CompleteOrder
        │
        ▼
  Persist OrderState = COMPLETED
  Return 201 OrderResponse
```

On any step failure, compensation steps run **in reverse order** before the error is returned. The final order status is either `COMPLETED`, `FAILED`, or `COMPENSATED`.

---

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Java 17 |
| Framework | Spring Boot 3.2 |
| Service communication | Spring Cloud OpenFeign |
| State persistence | PostgreSQL 16 + Flyway migrations |
| Idempotency store | Redis 7 |
| Resilience | Resilience4j (retry + circuit breaker) |
| Distributed tracing | Micrometer Tracing + Zipkin |
| Frontend | React 18 |
| Containerisation | Podman / Docker Compose |

---

## Running locally

### Option 1 — Full stack via Compose (recommended)

```bash
podman compose up
```

| Service | URL |
|---|---|
| Frontend | http://localhost:3000 |
| Orchestrator API | http://localhost:8080 |
| Inventory (mock) | http://localhost:8081 |
| Payment (mock) | http://localhost:8082 |
| Shipping (mock) | http://localhost:8083 |
| Notification (mock) | http://localhost:8084 |
| Zipkin traces | http://localhost:9411 |

### Option 2 — Orchestrator locally, infrastructure in Compose

```bash
# Start infrastructure + mock services only
podman compose up postgres redis zipkin inventory-service payment-service shipping-service notification-service

# Run orchestrator from source
cd orchestrator-service && mvn spring-boot:run
```

### Option 3 — Frontend dev server

```bash
cd frontend
npm install
npm start   # http://localhost:3000 — proxies /api/* to localhost:8080
```

---

## API

### Place an order

```http
POST /api/orders
Content-Type: application/json

{
  "customerId": "CUST-001",
  "shippingAddress": "123 Main St, Springfield",
  "idempotencyKey": "unique-request-id",
  "items": [
    {
      "productId": "PROD-001",
      "productName": "Widget",
      "quantity": 2,
      "unitPrice": 9.99
    }
  ]
}
```

Response `201 Created`:
```json
{
  "orderId": "a3f1c2d4-...",
  "status": "COMPLETED",
  "message": "COMPLETED",
  "createdAt": "2026-03-27T12:00:00",
  "updatedAt": "2026-03-27T12:00:01"
}
```

### Get order status

```http
GET /api/orders/{orderId}
```

### Order statuses

| Status | Meaning |
|---|---|
| `PENDING` | Order received, saga not started |
| `INVENTORY_RESERVED` | Inventory held |
| `PAYMENT_PROCESSED` | Payment taken |
| `SHIPMENT_CREATED` | Shipment booked |
| `COMPLETED` | All steps succeeded |
| `FAILED` | Step failed, compensation may not have run |
| `COMPENSATING` | Compensation in progress |
| `COMPENSATED` | Rolled back successfully |

---

## Simulating failures

Each mock service reads a `*_FAIL_RATE` environment variable (0.0–1.0). Set in `docker-compose.yml` or override at runtime:

```bash
podman compose up -e PAYMENT_FAIL_RATE=0.5   # 50% payment failures
```

This exercises the compensation logic without code changes.

---

## Project structure

```
java-order-processing-system/
├── orchestrator-service/        # Main Spring Boot service (port 8080)
│   ├── src/main/java/com/example/orchestrator/
│   │   ├── controller/          # REST endpoints
│   │   ├── orchestrator/        # SagaOrchestrator, OrderOrchestrator, interfaces
│   │   ├── steps/               # 6 forward steps
│   │   ├── compensations/       # 3 compensation steps
│   │   ├── client/              # Feign clients (one per backend service)
│   │   ├── model/               # DTOs + JPA entity
│   │   ├── repository/          # Spring Data JPA
│   │   ├── service/             # IdempotencyService, RetryService
│   │   └── exception/
│   └── src/main/resources/
│       ├── application.yml
│       └── db/migration/V1__create_order_state_table.sql
├── mock-backend-services/
│   ├── inventory-service/       # port 8081
│   ├── payment-service/         # port 8082
│   ├── shipping-service/        # port 8083
│   └── notification-service/    # port 8084
├── frontend/                    # React 18 SPA (port 3000)
│   └── src/
│       ├── App.js
│       └── components/
│           ├── OrderForm.js
│           └── OrderStatus.js
├── docker-compose.yml
└── README.md
```

See each subdirectory's `CLAUDE.md` for implementation details.

---

## Key design decisions

**Orchestration over choreography** — a single orchestrator owns the workflow. This makes the overall flow easy to read, debug, and trace compared to event-driven choreography where causality is implicit.

**Steps are Spring beans** — no mutable state on step classes; all shared state travels through `OrchestrationContext`. New steps can be added by implementing `OrchestrationStep`, creating an optional `CompensationStep`, and adding both to `OrderOrchestrator`.

**Idempotency at the API layer** — callers supply an `idempotencyKey`. Redis stores `key → orderId` for 24 hours. Duplicate requests return the original result without re-running the saga.

**Best-effort compensation** — if a compensation step itself fails, the error is logged and the remaining compensations continue. The order state reflects `COMPENSATED` or `FAILED` for manual follow-up.

**Optimistic locking** — `OrderState` uses `@Version` to prevent concurrent updates to the same order row.
