package com.obs.incident.domain;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record IncidentEventEntity(
        long id,
        UUID incidentId,
        String eventType,
        String message,
        String actor,
        Map<String, Object> metadata,
        Instant createdAt) {
}
