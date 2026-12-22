package com.obs.incident.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Minimal Prometheus HTTP API client used to compute documented service health.
 * All failures degrade gracefully (empty result) so the incident API stays available
 * even if Prometheus is temporarily unreachable.
 */
@Component
public class PrometheusClient {

    private final RestClient restClient;

    public PrometheusClient(RestClient.Builder builder,
                            @Value("${app.prometheus.url:http://localhost:9090}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    public OptionalDouble errorRate(String service) {
        String s = escape(service);
        String query = "sum(rate(app_http_requests_total{service=\"" + s + "\",status_code=~\"5..\"}[5m]))"
                + " / sum(rate(app_http_requests_total{service=\"" + s + "\"}[5m]))";
        return queryScalar(query);
    }

    public OptionalDouble p95LatencySeconds(String service) {
        String query = "histogram_quantile(0.95, sum by (le) "
                + "(rate(http_server_request_duration_seconds_bucket{service=\"" + escape(service) + "\"}[5m])))";
        return queryScalar(query);
    }

    public OptionalDouble up(String service) {
        return queryScalar("up{job=\"" + escape(service) + "\"}");
    }

    public Optional<Instant> lastTelemetry(String service) {
        OptionalDouble epochSeconds = queryScalar(
                "max(timestamp(app_http_requests_total{service=\"" + escape(service) + "\"}))");
        if (epochSeconds.isEmpty() || !Double.isFinite(epochSeconds.getAsDouble())) {
            return Optional.empty();
        }
        return Optional.of(Instant.ofEpochSecond((long) epochSeconds.getAsDouble()));
    }

    public OptionalDouble queryScalar(String query) {
        try {
            String form = "query=" + URLEncoder.encode(query, StandardCharsets.UTF_8);
            JsonNode root = restClient.post()
                    .uri("/api/v1/query")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(JsonNode.class);
            if (root == null || !"success".equals(root.path("status").asText())) {
                return OptionalDouble.empty();
            }
            JsonNode result = root.path("data").path("result");
            if (!result.isArray() || result.isEmpty()) {
                return OptionalDouble.empty();
            }
            JsonNode valueNode = result.get(0).path("value");
            if (!valueNode.isArray() || valueNode.size() < 2) {
                return OptionalDouble.empty();
            }
            double value = Double.parseDouble(valueNode.get(1).asText());
            return Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
        } catch (Exception e) {
            return OptionalDouble.empty();
        }
    }

    private String escape(String value) {
        return value == null ? "" : value.replace("\"", "");
    }
}
