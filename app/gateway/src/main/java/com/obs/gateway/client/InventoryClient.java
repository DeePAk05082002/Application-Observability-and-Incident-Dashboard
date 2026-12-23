package com.obs.gateway.client;

import com.obs.common.telemetry.DependencyMetrics;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapPropagator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Calls the downstream inventory service, creating a CLIENT span and injecting
 * W3C trace context so the trace continues across the service boundary.
 */
@Component
public class InventoryClient {

    private final RestClient restClient;
    private final Tracer tracer;
    private final TextMapPropagator propagator;
    private final DependencyMetrics dependencyMetrics;

    public InventoryClient(RestClient.Builder builder,
                           @Value("${inventory.base-url:http://localhost:8081}") String baseUrl,
                           Tracer tracer,
                           TextMapPropagator propagator,
                           DependencyMetrics dependencyMetrics) {
        this.restClient = builder.baseUrl(baseUrl).build();
        this.tracer = tracer;
        this.propagator = propagator;
        this.dependencyMetrics = dependencyMetrics;
    }

    /**
     * Records a failed inventory CLIENT span and dependency metrics for the
     * dependency-failure simulation without making a network call.
     */
    public void recordSimulatedFailure(String message) {
        Span clientSpan = tracer.spanBuilder("inventory.reserve")
                .setSpanKind(SpanKind.CLIENT)
                .setAttribute("app.operation", "reserve")
                .setAttribute("app.dependency", "inventory")
                .setAttribute("http.request.method", "POST")
                .setAttribute("server.address", "inventory")
                .startSpan();
        clientSpan.setAttribute("app.error_type", "InventoryUnavailableException");
        clientSpan.setStatus(StatusCode.ERROR, message);
        clientSpan.end();
        dependencyMetrics.recordCall("inventory", "error", Duration.ZERO);
    }

    public ReserveResponse reserve(String sku, int quantity) {
        Span clientSpan = tracer.spanBuilder("inventory.reserve")
                .setSpanKind(SpanKind.CLIENT)
                .setAttribute("app.operation", "reserve")
                .setAttribute("app.dependency", "inventory")
                .setAttribute("http.request.method", "POST")
                .setAttribute("server.address", "inventory")
                .startSpan();

        long startNanos = System.nanoTime();
        String outcome = "success";
        try (Scope ignored = clientSpan.makeCurrent()) {
            Map<String, String> headers = new HashMap<>();
            propagator.inject(Context.current(), headers, Map::put);

            ReserveResponse response = restClient.post()
                    .uri("/inventory/reserve")
                    .headers(httpHeaders -> headers.forEach(httpHeaders::set))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ReserveRequest(sku, quantity))
                    .retrieve()
                    .body(ReserveResponse.class);

            clientSpan.setAttribute("http.response.status_code", 200);
            return response;
        } catch (RestClientResponseException e) {
            outcome = "error";
            clientSpan.setAttribute("http.response.status_code", e.getStatusCode().value());
            clientSpan.recordException(e);
            clientSpan.setStatus(StatusCode.ERROR, "inventory returned " + e.getStatusCode().value());
            throw new InventoryUnavailableException(
                    "Inventory service returned HTTP " + e.getStatusCode().value(), e);
        } catch (RuntimeException e) {
            outcome = "error";
            clientSpan.recordException(e);
            clientSpan.setStatus(StatusCode.ERROR,
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            throw new InventoryUnavailableException("Inventory service call failed", e);
        } finally {
            long elapsedNanos = System.nanoTime() - startNanos;
            clientSpan.end();
            dependencyMetrics.recordCall("inventory", outcome, Duration.ofNanos(elapsedNanos));
        }
    }

    public record ReserveRequest(String sku, int quantity) {
    }

    public record ReserveResponse(String sku, int quantity, int remaining, boolean reserved) {
    }
}
