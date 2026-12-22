package com.obs.incident.domain;

public enum Severity {
    INFO,
    WARNING,
    CRITICAL;

    public static Severity parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Severity is required");
        }
        try {
            return Severity.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid severity: " + value);
        }
    }

    public static Severity fromAlertLabel(String value) {
        if (value == null || value.isBlank()) {
            return WARNING;
        }
        return switch (value.trim().toLowerCase()) {
            case "critical", "sev1", "p1" -> CRITICAL;
            case "info", "informational" -> INFO;
            default -> WARNING;
        };
    }
}
