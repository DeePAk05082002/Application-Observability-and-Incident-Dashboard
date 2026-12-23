package com.obs.incident.api.dto;

public record PatchIncidentRequest(
        String status,
        String severity,
        String assignedTo,
        String resolutionSummary,
        String actor) {
}
