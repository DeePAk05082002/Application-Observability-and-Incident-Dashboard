package com.obs.incident.domain;

import java.time.Instant;
import java.util.UUID;

public record ErrorGroupEntity(
        String fingerprint,
        UUID serviceId,
        String errorType,
        String normalizedMessage,
        Instant firstSeenAt,
        Instant lastSeenAt,
        long occurrenceCount,
        String sampleTraceId) {
}
