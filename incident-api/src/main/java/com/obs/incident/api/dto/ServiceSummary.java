package com.obs.incident.api.dto;

import java.time.Instant;
import java.util.UUID;

public record ServiceSummary(
        UUID id,
        String name,
        String environment,
        String description,
        String health,
        long activeAlerts,
        long openIncidents,
        Instant lastTelemetryAt,
        Double errorRate,
        Double p95LatencySeconds,
        Boolean available) {
}
