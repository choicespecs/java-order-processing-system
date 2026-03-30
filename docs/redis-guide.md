# Redis Guide — Connection, Inspection & Testing

Redis is used exclusively by `IdempotencyService` to store `idempotencyKey → orderId` mappings with a 24-hour TTL. This document covers how to connect to Redis, inspect live state, and test idempotency behaviour.

---

## Connection details

| Field    | Value       |
|----------|-------------|
| Host     | `localhost` |
| Port     | `6379`      |
| Password | none        |
| Database | `0` (default) |

Redis runs in the `redis` Docker container (Redis 7). Container port 6379 is mapped directly to host port 6379 — no offset unlike PostgreSQL.

---

## Key structure

The application writes exactly one key pattern:

```
idempotency:{caller-supplied-key}  →  {orderId UUID}
TTL: 86400 seconds (24 hours)
```

**Example:**
```
idempotency:CUST-001-1711234567890  →  3fa85f64-5717-4562-b3fc-2c963f66afa6
```

There are no other Redis keys written by this application. If you see additional keys they are leftover from previous test runs or external tooling.

---

## Connecting via redis-cli

### From the host machine

```bash
redis-cli -h localhost -p 6379
```

### From inside the Docker container

```bash
podman exec -it java-order-processing-system_redis_1 redis-cli
```

Or if using Docker Compose naming:
```bash
podman compose exec redis redis-cli
```

Once connected, the prompt shows `127.0.0.1:6379>`.

---

## Connecting via RedisInsight (GUI)

RedisInsight is a free desktop GUI from Redis Ltd — the equivalent of DataGrip for Redis.

1. Download from [redis.com/redis-enterprise/redis-insight](https://redis.com/redis-enterprise/redis-insight/).
2. Open RedisInsight → **Add Redis Database**.
3. Fill in:

   | Field    | Value       |
   |----------|-------------|
   | Host     | `localhost` |
   | Port     | `6379`      |
   | Name     | `order-processing-redis` (any label) |

4. Click **Add Redis Database** — no username or password required.
5. Select the database → open **Browser** to see all keys.
6. Click any key to view its value, type, and TTL.

---

## Useful redis-cli commands

### List all idempotency keys

```bash
KEYS idempotency:*
```

> **Note:** `KEYS` does a full scan and blocks Redis. Fine for local dev; use `SCAN` in production.

```bash
# Production-safe alternative
SCAN 0 MATCH idempotency:* COUNT 100
```

### Read a specific key

```bash
GET idempotency:CUST-001-1711234567890
```

Returns the `orderId` UUID, or `(nil)` if the key has expired or never existed.

### Check remaining TTL (seconds)

```bash
TTL idempotency:CUST-001-1711234567890
```

| Return value | Meaning                         |
|--------------|---------------------------------|
| Positive int | Seconds remaining until expiry  |
| `-1`         | Key exists but has no TTL set   |
| `-2`         | Key does not exist              |

### Check how many idempotency keys exist

```bash
DBSIZE
```

Returns the total number of keys in database 0. Should equal the number of orders submitted in the last 24 hours that included an `idempotencyKey`.

### Inspect key metadata

```bash
OBJECT ENCODING idempotency:CUST-001-1711234567890
# → embstr  (short string values use embedded string encoding)

DEBUG OBJECT idempotency:CUST-001-1711234567890
# → shows encoding, serialised length, LRU age
```

### Monitor all Redis commands in real time

```bash
MONITOR
```

Open in a second terminal before submitting an order. You will see each `SET` and `GET` call from `IdempotencyService` as they happen. Press `Ctrl+C` to stop.

### Delete a specific key (reset idempotency for one order)

```bash
DEL idempotency:CUST-001-1711234567890
```

Useful when re-testing the same idempotency key without waiting 24 hours.

### Flush all keys (full reset)

```bash
FLUSHDB
```

> **Warning:** deletes every key in database 0. Safe for local dev; never run in production.

---

## Testing idempotency

### 1. Submit an order with an idempotency key

```bash
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": "CUST-001",
    "shippingAddress": "123 Main St, Springfield, IL 62701",
    "idempotencyKey": "CUST-001-test-idem-001",
    "items": [
      { "productId": "PROD-001", "productName": "Widget A", "quantity": 1, "unitPrice": 19.99 }
    ]
  }'
```

Note the `orderId` returned in the response body.

### 2. Confirm the key is stored in Redis

```bash
redis-cli GET "idempotency:CUST-001-test-idem-001"
# → "3fa85f64-5717-4562-b3fc-2c963f66afa6"

redis-cli TTL "idempotency:CUST-001-test-idem-001"
# → 86399  (just under 24 hours)
```

### 3. Resubmit the same idempotency key

```bash
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": "CUST-001",
    "shippingAddress": "123 Main St, Springfield, IL 62701",
    "idempotencyKey": "CUST-001-test-idem-001",
    "items": [
      { "productId": "PROD-001", "productName": "Widget A", "quantity": 1, "unitPrice": 19.99 }
    ]
  }'
```

**Expected:** response contains the same `orderId` as the first call. The saga does not re-run — no new spans appear in Zipkin and no new row is written to `order_states`.

### 4. Confirm no duplicate row in PostgreSQL

```sql
SELECT order_id, status, created_at
FROM order_states
WHERE order_id = '<orderId-from-step-1>';
```

Exactly one row. `created_at` and `updated_at` match the first submission time.

### 5. Delete the key and resubmit (new order)

```bash
redis-cli DEL "idempotency:CUST-001-test-idem-001"
```

Now resubmit the same JSON body. A **new** `orderId` is returned and the saga runs again — a new row appears in `order_states`.

### 6. Submit without an idempotency key (no deduplication)

```bash
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": "CUST-001",
    "shippingAddress": "123 Main St, Springfield, IL 62701",
    "items": [
      { "productId": "PROD-001", "productName": "Widget A", "quantity": 1, "unitPrice": 19.99 }
    ]
  }'
```

No `idempotencyKey` field → no Redis write. Repeat this call as many times as you like; each submission creates a new order. Check with `KEYS idempotency:*` — the count does not increase.

---

## Testing concurrent duplicate protection

The idempotency key is written to Redis **before** the saga starts executing (see `OrderOrchestrator.processOrder`). This means two simultaneous requests with the same key cannot both run the saga.

To observe this, send two requests with the same idempotency key in rapid succession:

```bash
# Terminal 1
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{ "customerId": "CUST-001", "shippingAddress": "123 Main St", "idempotencyKey": "concurrent-test-001", "items": [{ "productId": "PROD-001", "productName": "Widget", "quantity": 1, "unitPrice": 10.00 }] }' &

# Terminal 2 (immediately)
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{ "customerId": "CUST-001", "shippingAddress": "123 Main St", "idempotencyKey": "concurrent-test-001", "items": [{ "productId": "PROD-001", "productName": "Widget", "quantity": 1, "unitPrice": 10.00 }] }'
```

Both responses should return the same `orderId`. Only one saga run appears in Zipkin.

---

## Checking Redis from the Spring Boot actuator

With `spring-boot-starter-data-redis` and actuator on the classpath, the health endpoint reports Redis connectivity:

```bash
curl http://localhost:8080/actuator/health | jq '.components.redis'
```

**Healthy response:**
```json
{
  "status": "UP",
  "details": {
    "version": "7.2.x"
  }
}
```

If Redis is down the orchestrator will still start but all idempotency checks will fail with an exception, and orders submitted **with** an idempotency key will be rejected.

---

## Redis configuration in the application

### `application.yml`

```yaml
spring:
  data:
    redis:
      host: ${REDIS_HOST:localhost}
      port: ${REDIS_PORT:6379}
```

Defaults are `localhost:6379` for `mvn spring-boot:run`. In Docker Compose, `REDIS_HOST=redis` and `REDIS_PORT=6379` are injected via environment variables and resolve to the `redis` container on the internal Docker network.

### `docker-compose.yml`

```yaml
redis:
  image: redis:7-alpine
  ports:
    - "6379:6379"
  healthcheck:
    test: ["CMD", "redis-cli", "ping"]
    interval: 5s
    timeout: 3s
    retries: 5
```

### `IdempotencyService.java`

| Constant     | Value              | Notes                                      |
|--------------|--------------------|--------------------------------------------|
| `KEY_PREFIX` | `idempotency:`     | Namespaces keys; avoids collisions          |
| `TTL`        | `Duration.ofHours(24)` | Keys auto-expire after 24 hours        |

The service uses `StringRedisTemplate` (Spring's Redis client) which serialises both key and value as plain UTF-8 strings. No custom serialisers are configured.

---

## Running the orchestrator locally against Dockerised Redis

When running `mvn spring-boot:run` on the host instead of inside Docker, Redis must be started first:

```bash
podman compose up -d redis
```

The orchestrator connects to `localhost:6379` by default — no environment variables needed.

To confirm connectivity before starting the orchestrator:

```bash
redis-cli ping
# → PONG
```
