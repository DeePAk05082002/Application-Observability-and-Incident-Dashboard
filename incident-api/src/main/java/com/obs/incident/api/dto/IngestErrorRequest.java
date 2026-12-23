package com.obs.incident.api.dto;

import jakarta.validation.constraints.NotBlank;

import java.time.Instant;

public record IngestErrorRequest(
        @NotBlank String service,
        @NotBlank String errorType,
        String operation,
        @NotBlank String message,
        String traceId,
        Instant timestamp) {
}
