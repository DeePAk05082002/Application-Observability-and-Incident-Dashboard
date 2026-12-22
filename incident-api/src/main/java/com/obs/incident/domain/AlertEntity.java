package com.obs.incident.domain;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AlertEntity(
        UUID id,
        String fingerprint,
        String name,
        UUID serviceId,
        String severity,
        String status,
        Instant startsAt,
        Instant endsAt,
        Map<String, Object> labels,
        Map<String, Object> annotations) {
}
