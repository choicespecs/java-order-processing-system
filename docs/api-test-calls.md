# API Test Calls

Test calls for all services. Stack runs via `podman compose up`; default ports are listed per service.

---

## Ports

| Service              | Port |
|----------------------|------|
| orchestrator-service | 8080 |
| inventory-service    | 8081 |
| payment-service      | 8082 |
| shipping-service     | 8083 |
| notification-service | 8084 |

---

## Orchestrator Service (port 8080)

### GET / — Service discovery

**curl**
```bash
curl http://localhost:8080/
```

**Bruno / HTTP file**
```
GET http://localhost:8080/
```

---

### GET /actuator/health — Health check

**curl**
```bash
curl http://localhost:8080/actuator/health
```

---

### POST /api/orders — Place an order (happy path)

**curl**
```bash
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": "CUST-001",
    "shippingAddress": "123 Main St, Springfield, IL 62701",
    "items": [
      {
        "productId": "PROD-001",
        "productName": "Widget A",
        "quantity": 2,
        "unitPrice": 19.99
      },
      {
        "productId": "PROD-002",
        "productName": "Widget B",
        "quantity": 1,
        "unitPrice": 49.99
      }
    ]
  }'
```

**curl with idempotency key** (re-submit the same key → same response, saga does not re-run)
```bash
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": "CUST-001",
    "shippingAddress": "123 Main St, Springfield, IL 62701",
    "idempotencyKey": "CUST-001-550e8400-e29b-41d4-a716-446655440000",
    "items": [
      {
        "productId": "PROD-001",
        "productName": "Widget A",
        "quantity": 1,
        "unitPrice": 19.99
      }
    ]
  }'
```

**Expected responses**

| Outcome           | HTTP status              | `status` field in body |
|-------------------|--------------------------|------------------------|
| Saga completed    | `201 Created`            | `COMPLETED`            |
| Saga failed       | `422 Unprocessable`      | `FAILED` or `COMPENSATED` |
| In-flight (async) | `202 Accepted`           | `PENDING`              |

**Bruno**
```
POST http://localhost:8080/api/orders
Content-Type: application/json

{
  "customerId": "CUST-001",
  "shippingAddress": "123 Main St, Springfield, IL 62701",
  "items": [
    {
      "productId": "PROD-001",
      "productName": "Widget A",
      "quantity": 2,
      "unitPrice": 19.99
    }
  ]
}
```

**Postman**

- Method: `POST`
- URL: `http://localhost:8080/api/orders`
- Body → Raw → JSON:
```json
{
  "customerId": "CUST-001",
  "shippingAddress": "123 Main St, Springfield, IL 62701",
  "items": [
    {
      "productId": "PROD-001",
      "productName": "Widget A",
      "quantity": 2,
      "unitPrice": 19.99
    }
  ]
}
```

---

### GET /api/orders/{orderId} — Get order status

Replace `{orderId}` with the `orderId` returned by `POST /api/orders`.

**curl**
```bash
curl http://localhost:8080/api/orders/550e8400-e29b-41d4-a716-446655440000
```

**Bruno**
```
GET http://localhost:8080/api/orders/{{orderId}}
```

**Postman**

- Method: `GET`
- URL: `http://localhost:8080/api/orders/{{orderId}}`
- Set `orderId` as a collection variable or path variable.

---

## Inventory Service (port 8081)

### POST /inventory/validate — Check stock availability

**curl**
```bash
curl -X POST http://localhost:8081/inventory/validate \
  -H "Content-Type: application/json" \
  -d '{
    "orderId": "test-order-001",
    "items": [
      {"productId": "PROD-001", "quantity": 2},
      {"productId": "PROD-002", "quantity": 1}
    ]
  }'
```

**Expected response (all in stock)**
```json
{ "available": true, "unavailableProductIds": [] }
```

**Expected response (simulated failure via `INVENTORY_FAIL_RATE`)**
```json
{ "available": false, "unavailableProductIds": ["PRODUCT-SIMULATED"] }
```

---

### POST /inventory/reserve — Reserve stock

**curl**
```bash
curl -X POST http://localhost:8081/inventory/reserve \
  -H "Content-Type: application/json" \
  -d '{
    "orderId": "test-order-001",
    "items": [
      {"productId": "PROD-001", "quantity": 2}
    ]
  }'
```

**Expected response**
```json
{ "reservationId": "a1b2c3d4-..." }
```

---

### DELETE /inventory/reserve/{reservationId} — Release reservation (compensation)

**curl**
```bash
curl -X DELETE http://localhost:8081/inventory/reserve/a1b2c3d4-e5f6-7890-abcd-ef1234567890
```

**Expected response:** `200 OK` (empty body)

---

## Payment Service (port 8082)

### POST /payments/process — Charge customer

**curl**
```bash
curl -X POST http://localhost:8082/payments/process \
  -H "Content-Type: application/json" \
  -d '{
    "orderId": "test-order-001",
    "customerId": "CUST-001",
    "amount": 89.97,
    "currency": "USD"
  }'
```

**Expected response (approved)**
```json
{
  "paymentId": "f47ac10b-...",
  "status": "APPROVED",
  "transactionId": "TXN-A1B2C3D4"
}
```

**Simulated failure response:** `422 Unprocessable Entity` (empty body) — triggered by `PAYMENT_FAIL_RATE`.

---

### POST /payments/{paymentId}/refund — Refund payment (compensation)

**curl**
```bash
curl -X POST http://localhost:8082/payments/f47ac10b-58cc-4372-a567-0e02b2c3d479/refund
```

**Expected response:** `200 OK` (empty body)

---

## Shipping Service (port 8083)

### POST /shipments — Create shipment

**curl**
```bash
curl -X POST http://localhost:8083/shipments \
  -H "Content-Type: application/json" \
  -d '{
    "orderId": "test-order-001",
    "customerId": "CUST-001",
    "shippingAddress": "123 Main St, Springfield, IL 62701",
    "items": [
      {"productId": "PROD-001", "quantity": 2}
    ]
  }'
```

**Expected response**
```json
{
  "shipmentId": "c8e3f1a2-...",
  "trackingNumber": "TRACK-A1B2C3D4E5",
  "estimatedDelivery": "2026-04-04"
}
```

**Simulated failure response:** `500 Internal Server Error` — triggered by `SHIPPING_FAIL_RATE`.

---

### DELETE /shipments/{shipmentId} — Cancel shipment (compensation)

**curl**
```bash
curl -X DELETE http://localhost:8083/shipments/c8e3f1a2-e3f4-5678-bcde-f12345678901
```

**Expected response:** `200 OK` (empty body)

---

## Notification Service (port 8084)

### POST /notifications/send — Send notification

**curl**
```bash
curl -X POST http://localhost:8084/notifications/send \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": "CUST-001",
    "orderId": "test-order-001",
    "type": "ORDER_CONFIRMED",
    "message": "Your order has been confirmed and is being processed."
  }'
```

**Expected response:** `200 OK` (empty body). The notification is logged server-side only — no email or SMS is sent.

---

## Failure Simulation

Set environment variables in `docker-compose.yml` to force failure paths through the saga:

```yaml
# docker-compose.yml
inventory-service:
  environment:
    INVENTORY_FAIL_RATE: "0.5"   # 50% of validate calls return available: false

payment-service:
  environment:
    PAYMENT_FAIL_RATE: "1.0"     # All payment calls return 422 (always compensate)

shipping-service:
  environment:
    SHIPPING_FAIL_RATE: "0.3"    # 30% of shipment calls return 500
```

Restart the affected container after changing rates:
```bash
podman compose up -d --force-recreate payment-service
```

**Saga compensation chain by failure point:**

| Step that fails       | Steps compensated (in reverse order)     |
|-----------------------|------------------------------------------|
| Validate inventory    | none (no side effects yet)               |
| Reserve inventory     | none (reserve itself failed, nothing held) |
| Process payment       | Release inventory reservation            |
| Create shipment       | Refund payment → Release inventory       |
| Send notification     | not compensated (best-effort)            |

---

## Postman Collection Setup

1. Create a new collection: **Order Processing System**
2. Add a collection variable `baseUrl = http://localhost:8080`
3. Add environment variables per service:
   - `inventoryUrl = http://localhost:8081`
   - `paymentUrl = http://localhost:8082`
   - `shippingUrl = http://localhost:8083`
   - `notificationUrl = http://localhost:8084`
4. Use a **Test** script on `POST /api/orders` to capture the returned `orderId`:
   ```javascript
   const body = pm.response.json();
   pm.collectionVariables.set("orderId", body.orderId);
   ```
5. `GET /api/orders/{{orderId}}` then uses the captured variable automatically.

## Bruno Collection Setup

1. Create a Bruno collection folder: `order-processing/`
2. Set collection-level variables in `bruno.json`:
   ```json
   {
     "version": "1",
     "vars": {
       "baseUrl": "http://localhost:8080",
       "inventoryUrl": "http://localhost:8081",
       "paymentUrl": "http://localhost:8082",
       "shippingUrl": "http://localhost:8083",
       "notificationUrl": "http://localhost:8084"
     }
   }
   ```
3. Capture `orderId` in the post-response script of `place-order.bru`:
   ```javascript
   bru.setVar("orderId", res.body.orderId);
   ```
