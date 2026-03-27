# mock-backend-services

Four minimal Spring Boot services that stub the external systems consumed by `orchestrator-service` via Feign clients. They are **not** production implementations — they exist solely to make the saga runnable end-to-end locally.

## Services

| Service | Port | Simulates |
|---|---|---|
| `inventory-service` | 8081 | Warehouse inventory system |
| `payment-service` | 8082 | Payment processor |
| `shipping-service` | 8083 | Fulfilment / courier |
| `notification-service` | 8084 | Email / SMS gateway |

## Endpoints

### inventory-service
| Method | Path | Description |
|---|---|---|
| `POST` | `/inventory/validate` | Returns `available: true/false` |
| `POST` | `/inventory/reserve` | Returns `reservationId` (UUID) |
| `DELETE` | `/inventory/reserve/{reservationId}` | Releases reservation (compensation) |

### payment-service
| Method | Path | Description |
|---|---|---|
| `POST` | `/payments/process` | Returns `paymentId`, `transactionId` |
| `POST` | `/payments/{paymentId}/refund` | Refunds payment (compensation) |

### shipping-service
| Method | Path | Description |
|---|---|---|
| `POST` | `/shipments` | Returns `shipmentId`, `trackingNumber` |
| `DELETE` | `/shipments/{shipmentId}` | Cancels shipment (compensation) |

### notification-service
| Method | Path | Description |
|---|---|---|
| `POST` | `/notifications/send` | Logs notification; always 200 |

## Simulating failures

Each service (except notification) reads a `*_FAIL_RATE` environment variable (0.0–1.0).

```yaml
# docker-compose.yml example
environment:
  PAYMENT_FAIL_RATE: "0.3"   # 30% of payment requests fail
```

Use this to exercise the saga's compensation logic without code changes.

## Adding a new mock service

1. Copy an existing service directory (e.g. `inventory-service/`).
2. Update `pom.xml` artifactId, `application.yml` port, package names, and controller endpoints.
3. Register the new module in the root `pom.xml` `<modules>` block.
4. Add a service entry to `docker-compose.yml`.
5. Create the corresponding `@FeignClient` in `orchestrator-service/client/`.
