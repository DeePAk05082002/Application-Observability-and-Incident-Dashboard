package com.obs.common.telemetry;

import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class TelemetryFilterTest {

    @Test
    void extractsTraceparentAndPublishesCorrelationIdsInMdc() throws Exception {
        OpenTelemetrySdk otel = OpenTelemetrySdk.builder()
                .setTracerProvider(SdkTracerProvider.builder().build())
                .setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
                .build();

        TelemetryFilter filter = new TelemetryFilter(
                otel.getTracer("test"),
                otel.getPropagators().getTextMapPropagator(),
                "gateway", "local");

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders");
        request.addHeader("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<String> traceId = new AtomicReference<>();
        AtomicReference<String> spanId = new AtomicReference<>();
        AtomicReference<String> requestId = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> {
            traceId.set(MDC.get("trace_id"));
            spanId.set(MDC.get("span_id"));
            requestId.set(MDC.get("request_id"));
        });

        assertThat(traceId.get()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
        assertThat(spanId.get()).isNotBlank();
        assertThat(requestId.get()).isNotBlank();
        assertThat(response.getHeader("X-Request-Id")).isEqualTo(requestId.get());
        assertThat(MDC.get("trace_id")).isNull();
    }
}
