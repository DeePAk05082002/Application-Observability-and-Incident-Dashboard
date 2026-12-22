package com.obs.incident.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

public record CreateIncidentRequest(
        @NotBlank String title,
        String description,
        @NotBlank String severity,
        @NotNull UUID serviceId,
        List<String> traceIds,
        List<String> errorFingerprints) {
}
