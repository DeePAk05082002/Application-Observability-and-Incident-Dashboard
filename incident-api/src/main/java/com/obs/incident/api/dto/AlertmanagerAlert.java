package com.obs.incident.api.dto;

import java.time.Instant;
import java.util.Map;

public record AlertmanagerAlert(
        String status,
        String fingerprint,
        Instant startsAt,
        Instant endsAt,
        Map<String, String> labels,
        Map<String, String> annotations) {
}
