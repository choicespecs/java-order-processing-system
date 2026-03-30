# Zipkin & Micrometer Tracing

This document covers how distributed tracing is set up in the orchestrator service, how to read traces in Zipkin, and how to extend instrumentation.

## How it works

The tracing stack has three layers:

1. **Micrometer Tracing** — Spring Boot 3's unified tracing facade (replaces Spring Cloud Sleuth)
2. **Brave** — the underlying tracer implementation (via `micrometer-tracing-bridge-brave`)
3. **Zipkin** — the trace storage and UI (receives spans via `zipkin-reporter-brave`)

When a request enters the orchestrator, Brave creates a **trace** (identified by a `traceId`) and a root **span**. Each outbound Feign call to a backend service creates a child span. Spans are batched and sent to Zipkin's `/api/v2/spans` endpoint when they complete.

```
HTTP POST /api/orders
  └── traceId: abc123
        ├── span: OrderController.createOrder
        ├── span: GET inventory-service/api/inventory/validate
        ├── span: POST inventory-service/api/inventory/reserve
        ├── span: POST payment-service/api/payments/process
        ├── span: POST shipping-service/api/shipments
        ├── span: POST notification-service/api/notifications
        └── span: GET shipping-service/api/shipments/{id}/complete
```

## Dependencies (pom.xml)

```xml
<!-- Micrometer Tracing facade + Brave bridge -->
<dependency>
    <groupId>io.micrometer</groupId>
    <artifactId>micrometer-tracing-bridge-brave</artifactId>
</dependency>

<!-- Zipkin reporter — sends completed spans to Zipkin -->
<dependency>
    <groupId>io.zipkin.reporter2</groupId>
    <artifactId>zipkin-reporter-brave</artifactId>
</dependency>

<!-- Actuator — required to enable the management.tracing config -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>
```

Both `micrometer-tracing-bridge-brave` and `zipkin-reporter-brave` versions are managed by the Spring Boot BOM — no explicit version needed.

## Configuration (application.yml)

```yaml
management:
  tracing:
    sampling:
      probability: 1.0          # sample every request (use 0.1 in production)
  zipkin:
    tracing:
      endpoint: ${ZIPKIN_URL:http://localhost:9411}/api/v2/spans
```

**`sampling.probability`**
- `1.0` = 100% of requests are traced. Good for development.
- In production, set this to `0.1` (10%) or lower to reduce overhead and Zipkin storage.

**`ZIPKIN_URL`**
- Defaults to `http://localhost:9411` for local development.
- In Docker Compose it is overridden to `http://zipkin:9411` via the `orchestrator-service` environment block.

## Zipkin in Docker Compose

```yaml
zipkin:
  image: openzipkin/zipkin:latest
  ports:
    - "9411:9411"
```

The orchestrator passes `ZIPKIN_URL: http://zipkin:9411` in its `environment` block, which resolves to the Zipkin container on the Docker network.

## Accessing the Zipkin UI

Start the stack:

```bash
podman compose up
```

Open **http://localhost:9411** in your browser.

### Finding a trace

1. Submit an order via the frontend (`http://localhost:3000`) or with curl.
2. In Zipkin, click **"Find Traces"**.
3. Filter by service name `orchestrator-service` and click **Run Query**.
4. Click any trace row to see the span waterfall.

The `traceId` is also logged by the orchestrator on every request line (included automatically when `logging.pattern.correlation` is set, or visible in the JSON log output as `traceId` / `spanId`).

### Reading the span waterfall

| Column | Meaning |
|--------|---------|
| Service name | Which service owns the span |
| Span name | HTTP method + path, or a custom name |
| Duration bar | Wall-clock time; gaps between bars are network latency |
| Annotations | `cs` client-sent, `cr` client-received, `ss` server-sent, `sr` server-received |

A red span means the span was tagged with `error=true`. Click it to see the error message and stack tags.

## What is instrumented automatically

Spring Boot auto-configures Micrometer Tracing for:

- **Incoming HTTP requests** — every request handled by `@RestController` creates a root span tagged with HTTP method, path, and status.
- **Outbound Feign calls** — `spring-cloud-starter-openfeign` integrates with Micrometer; each Feign call becomes a child span with the remote service URL.
- **`@Async` and `@Scheduled` methods** — context is propagated if `spring-boot-starter-actuator` is on the classpath.

Spring Data JPA and Redis calls are **not** traced by default with this setup. Add `datasource-micrometer-spring-boot` or `spring-data-commons` instrumentation if SQL span visibility is needed.

## Adding custom spans

Inject `io.micrometer.tracing.Tracer` to create spans manually around logic that is not auto-instrumented:

```java
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;

@Service
@RequiredArgsConstructor
public class SomeService {

    private final Tracer tracer;

    public void doWork() {
        Span span = tracer.nextSpan().name("my-custom-operation").start();
        try (Tracer.SpanInScope ws = tracer.withSpan(span)) {
            span.tag("orderId", "123");
            // ... business logic ...
        } catch (Exception e) {
            span.error(e);
            throw e;
        } finally {
            span.end();
        }
    }
}
```

Key points:
- Always call `span.end()` in a `finally` block — an un-ended span is never exported to Zipkin.
- Use `span.error(e)` to mark the span failed; Zipkin will highlight it red.
- Use `span.tag(key, value)` to attach searchable metadata (e.g. `orderId`, `customerId`).

## Propagating trace context across async boundaries

The Brave bridge handles `ThreadLocal` propagation automatically for synchronous calls. If you use `CompletableFuture`, `@Async`, or a custom `ExecutorService`, wrap the executor with Micrometer's context-propagating decorator:

```java
// In a @Configuration class
@Bean
public Executor tracingExecutor(Tracer tracer) {
    return new ContextExecutorService(
        Executors.newFixedThreadPool(4),
        () -> ContextSnapshot.captureAll()
    );
}
```

Without this, child threads start a new root trace, breaking the waterfall view in Zipkin.

## Correlating logs with traces

When Micrometer Tracing is on the classpath, Spring Boot automatically adds `traceId` and `spanId` to the MDC. They appear in logs if the log pattern includes `%X{traceId}` / `%X{spanId}`:

```yaml
logging:
  pattern:
    level: "%5p [${spring.application.name},%X{traceId},%X{spanId}]"
```

Example log line:
```
INFO  [orchestrator-service,66b3f2a1c4e8d901,c4e8d90166b3f2a1] Processing order ord-abc
```

Copy the `traceId` and paste it into the Zipkin search bar (**Search by Trace ID**) to jump directly to that request's trace.

## Sampling in production

100% sampling (`probability: 1.0`) is expensive at scale. Common strategies:

| Strategy | Config | Use case |
|----------|--------|----------|
| Fixed rate | `probability: 0.1` | High-traffic services, baseline visibility |
| Always sample errors | Custom `Sampler` bean | Capture all failures, sample successes |
| Head-based by route | Custom `Sampler` bean | 100% on `/api/orders`, 1% on `/actuator/health` |

To always sample on errors, implement `io.micrometer.tracing.SamplerFunction` or a Brave `Sampler` bean and register it as a `@Primary` bean — Spring Boot will prefer it over the default probability sampler.

## Troubleshooting

**No traces appear in Zipkin**
- Confirm Zipkin is running: `curl http://localhost:9411/health` should return `{"status":"UP"}`.
- Check the orchestrator logs for `Cannot send spans to Zipkin` — usually a network/URL misconfiguration.
- Verify `ZIPKIN_URL` env var is set correctly in Docker Compose.
- Ensure `management.tracing.sampling.probability` is greater than `0`.

**Spans missing for some Feign calls**
- Confirm `spring-cloud-starter-openfeign` is on the classpath (it is — see `pom.xml`).
- The Feign client must be invoked within an active span context (i.e. on a traced request thread). Calls from `@Scheduled` methods start a new trace, which is correct behaviour.

**`traceId` not appearing in logs**
- Add `%X{traceId}` to your logging pattern (see above).
- If using Logback JSON layout, include `includeMDC: true`.
