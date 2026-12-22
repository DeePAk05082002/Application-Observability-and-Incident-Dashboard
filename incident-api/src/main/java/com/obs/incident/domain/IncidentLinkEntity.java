package com.obs.incident.domain;

import java.util.UUID;

public record IncidentLinkEntity(
        long id,
        UUID incidentId,
        String traceId,
        String logQuery,
        String errorFingerprint,
        UUID alertId) {
}
