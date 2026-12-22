package com.obs.common.telemetry;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;

class HttpMetricsFilterTest {

    @Test
    void recordsRequestMetricsUsingTemplatedRoute() throws Exception {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        HttpMetricsFilter filter = new HttpMetricsFilter(registry);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders/123");
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/orders/{id}");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(200);

        filter.doFilter(request, response, (req, res) -> {
        });

        assertThat(registry.get("app.http.requests")
                .tags("method", "GET", "route", "/api/orders/{id}", "status_code", "200")
                .counter().count()).isEqualTo(1.0);
        assertThat(registry.get("http.server.request.duration")
                .tag("route", "/api/orders/{id}")
                .timer().count()).isEqualTo(1);
        assertThat(registry.get("app.http.active.requests").gauge().value()).isEqualTo(0.0);
    }

    @Test
    void recordsErrorMetricFor5xx() throws Exception {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        HttpMetricsFilter filter = new HttpMetricsFilter(registry);

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/checkout");
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/checkout");
        request.setAttribute("obs.error_type", "SimulatedFailure");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(503);

        filter.doFilter(request, response, (req, res) -> {
        });

        assertThat(registry.get("app.errors")
                .tags("error_type", "SimulatedFailure", "operation", "/api/checkout")
                .counter().count()).isEqualTo(1.0);
    }

    @Test
    void skipsActuatorEndpoints() throws Exception {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        HttpMetricsFilter filter = new HttpMetricsFilter(registry);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/prometheus");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {
        });

        assertThat(registry.find("app.http.requests").counter()).isNull();
    }

    @Test
    void normalizesPathSegmentsWhenNoRoutePatternIsAvailable() throws Exception {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        HttpMetricsFilter filter = new HttpMetricsFilter(registry);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders/12345");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(200);

        filter.doFilter(request, response, (req, res) -> {
        });

        assertThat(registry.get("app.http.requests")
                .tags("method", "GET", "route", "/api/orders/{id}", "status_code", "200")
                .counter().count()).isEqualTo(1.0);
    }
}
