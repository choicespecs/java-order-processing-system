package com.example.orchestrator;

import brave.Tracing;
import brave.propagation.TraceContext;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires distributed tracing into Feign clients by propagating the active Brave span's
 * trace context as B3 headers on every outgoing request.
 *
 * <p><b>Why this is needed:</b> {@code feign-micrometer}'s {@code MicrometerObservationCapability}
 * creates client-side observations but does not inject propagation headers into the outgoing
 * HTTP request (Feign's {@code Request} is immutable by the time the capability wraps it).
 * Without B3 headers, the backend services start their own root spans instead of child spans,
 * so nothing links back to the orchestrator's trace.
 *
 * <p><b>What this does:</b> the {@link RequestInterceptor} runs against the mutable
 * {@link RequestTemplate} before the request is built. It reads the current Brave span from
 * the thread-local context and injects {@code X-B3-TraceId}, {@code X-B3-SpanId}, and
 * {@code X-B3-Sampled} headers via Brave's own propagation injector. Backend services
 * instrumented with {@code micrometer-tracing-bridge-brave} automatically read these
 * headers and create their server spans as children of the current orchestrator span.
 */
@Configuration
public class TracingConfiguration {

    /**
     * Registers a Feign {@link RequestInterceptor} that injects B3 trace headers into every
     * outgoing Feign request. Spring Cloud OpenFeign picks up all {@code RequestInterceptor}
     * beans from the application context and applies them to every client.
     *
     * @param tracing the auto-configured Brave {@link Tracing} instance, which provides
     *                both the current-span accessor and the B3 propagation injector
     * @return a {@link RequestInterceptor} that stamps each request with the active trace context
     */
    @Bean
    public RequestInterceptor b3PropagationInterceptor(Tracing tracing) {
        TraceContext.Injector<RequestTemplate> injector =
                tracing.propagation().injector((template, key, value) -> template.header(key, value));
        return template -> {
            brave.Span currentSpan = tracing.tracer().currentSpan();
            if (currentSpan != null) {
                injector.inject(currentSpan.context(), template);
            }
        };
    }
}
