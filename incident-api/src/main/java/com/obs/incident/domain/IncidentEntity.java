package com.obs.incident.domain;

import java.time.Instant;
import java.util.UUID;

public record IncidentEntity(
        UUID id,
        String title,
        String description,
        Severity severity,
        IncidentStatus status,
        UUID serviceId,
        Instant createdAt,
        Instant acknowledgedAt,
        String acknowledgedBy,
        Instant resolvedAt,
        String assignedTo,
        String resolutionSummary) {
}
