package com.obs.common.telemetry;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Emits the RED metrics contract:
 * <ul>
 *   <li>{@code app_http_requests_total{method,route,status_code}}</li>
 *   <li>{@code http_server_request_duration_seconds{method,route,status_code}}</li>
 *   <li>{@code app_http_active_requests}</li>
 *   <li>{@code app_errors_total{error_type,operation}} for 5xx</li>
 * </ul>
 * Route tags use the templated Spring route (e.g. {@code /api/orders/{id}}), never raw IDs.
 */
public class HttpMetricsFilter extends OncePerRequestFilter {

    private static final Duration[] LATENCY_BUCKETS = {
            Duration.ofMillis(5), Duration.ofMillis(10), Duration.ofMillis(25),
            Duration.ofMillis(50), Duration.ofMillis(100), Duration.ofMillis(250),
            Duration.ofMillis(500), Duration.ofMillis(1000), Duration.ofMillis(2500),
            Duration.ofMillis(5000), Duration.ofMillis(10000)
    };

    private final MeterRegistry registry;
    private final AtomicInteger activeRequests = new AtomicInteger(0);

    public HttpMetricsFilter(MeterRegistry registry) {
        this.registry = registry;
        Gauge.builder("app.http.active.requests", activeRequests, AtomicInteger::get)
                .description("In-flight HTTP requests")
                .register(registry);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/actuator") || path.startsWith("/simulate");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        long startNanos = System.nanoTime();
        activeRequests.incrementAndGet();
        Throwable failure = null;
        try {
            filterChain.doFilter(request, response);
        } catch (ServletException | IOException | RuntimeException e) {
            failure = e;
            throw e;
        } finally {
            activeRequests.decrementAndGet();
            int statusCode = failure != null ? 500 : response.getStatus();
            String method = request.getMethod();
            String path = request.getRequestURI();
            Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            String route = pattern != null ? pattern.toString() : RouteNormalizer.normalize(path);
            String status = String.valueOf(statusCode);

            registry.counter("app.http.requests",
                    "method", method, "route", route, "status_code", status).increment();

            Timer timer = Timer.builder("http.server.request.duration")
                    .tags("method", method, "route", route, "status_code", status)
                    .serviceLevelObjectives(LATENCY_BUCKETS)
                    .register(registry);
            timer.record(Duration.ofNanos(System.nanoTime() - startNanos));

            if (statusCode >= 500) {
                Object attr = request.getAttribute("obs.error_type");
                String errorType = attr != null ? attr.toString()
                        : (failure != null ? failure.getClass().getSimpleName() : "HttpServerError");
                Counter.builder("app.errors")
                        .tags("error_type", errorType, "operation", route)
                        .register(registry)
                        .increment();
            }
        }
    }
}
