package com.obs.incident.api.dto;

public record WebhookResult(
        int processed,
        int newAlerts,
        int duplicates,
        int newIncidents,
        int resolvedEvents) {
}
