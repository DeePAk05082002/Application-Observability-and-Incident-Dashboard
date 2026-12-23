package com.obs.common.telemetry;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.context.propagation.TextMapPropagator;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.util.Collections;
import java.util.UUID;

/**
 * Server-side OpenTelemetry span creation, W3C context extraction, and MDC correlation.
 * Populates trace_id / span_id / request_id / service / env for structured logs.
 */
public class TelemetryFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(TelemetryFilter.class);

    private static final TextMapGetter<HttpServletRequest> REQUEST_GETTER = new TextMapGetter<>() {
        @Override
        public Iterable<String> keys(HttpServletRequest carrier) {
            return Collections.list(carrier.getHeaderNames());
        }

        @Override
        public String get(HttpServletRequest carrier, String key) {
            return carrier == null ? null : carrier.getHeader(key);
        }
    };

    private final Tracer tracer;
    private final TextMapPropagator propagator;
    private final String serviceName;
    private final String environment;

    public TelemetryFilter(Tracer tracer, TextMapPropagator propagator,
                           String serviceName, String environment) {
        this.tracer = tracer;
        this.propagator = propagator;
        this.serviceName = serviceName;
        this.environment = environment;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String requestId = request.getHeader("X-Request-Id");
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }

        String method = request.getMethod();
        String path = request.getRequestURI();
        Context extracted = propagator.extract(Context.current(), request, REQUEST_GETTER);

        Span span = tracer.spanBuilder("HTTP " + method + " " + path)
                .setSpanKind(SpanKind.SERVER)
                .setParent(extracted)
                .setAttribute("http.request.method", method)
                .setAttribute("url.path", path)
                .setAttribute("service.name", serviceName)
                .setAttribute("deployment.environment", environment)
                .startSpan();

        Throwable failure = null;
        long startNanos = System.nanoTime();
        try (Scope ignored = extracted.with(span).makeCurrent()) {
            var spanContext = span.getSpanContext();
            if (spanContext.isValid()) {
                MDC.put("trace_id", spanContext.getTraceId());
                MDC.put("span_id", spanContext.getSpanId());
            }
            MDC.put("request_id", requestId);
            response.setHeader("X-Request-Id", requestId);
            filterChain.doFilter(request, response);
        } catch (ServletException | IOException | RuntimeException e) {
            failure = e;
            span.recordException(e);
            span.setStatus(StatusCode.ERROR, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            throw e;
        } finally {
            Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            String route = pattern != null ? pattern.toString() : RouteNormalizer.normalize(path);
            span.setAttribute("http.route", route);
            span.updateName("HTTP " + method + " " + route);
            span.setAttribute("http.response.status_code", response.getStatus());
            if (failure == null && response.getStatus() >= 500) {
                span.setStatus(StatusCode.ERROR, "HTTP " + response.getStatus());
            }
            if (!path.startsWith("/actuator")) {
                long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
                log.info("HTTP {} {} -> {} ({} ms)", method, route, response.getStatus(), durationMs);
            }
            span.end();
            MDC.remove("trace_id");
            MDC.remove("span_id");
            MDC.remove("request_id");
        }
    }
}
