package com.obs.incident.domain;

import java.time.Instant;
import java.util.UUID;

public record ServiceEntity(
        UUID id,
        String name,
        String environment,
        String description,
        Instant createdAt,
        Instant updatedAt) {
}
