package com.obs.incident.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public enum IncidentStatus {
    DETECTED("detected"),
    ACKNOWLEDGED("acknowledged"),
    INVESTIGATING("investigating"),
    MITIGATED("mitigated"),
    RESOLVED("resolved");

    private static final Map<IncidentStatus, Set<IncidentStatus>> ALLOWED = Map.of(
            DETECTED, EnumSet.of(ACKNOWLEDGED),
            ACKNOWLEDGED, EnumSet.of(INVESTIGATING),
            INVESTIGATING, EnumSet.of(MITIGATED, RESOLVED),
            MITIGATED, EnumSet.of(RESOLVED),
            RESOLVED, EnumSet.noneOf(IncidentStatus.class)
    );

    private final String dbValue;

    IncidentStatus(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }

    public static IncidentStatus fromDb(String value) {
        for (IncidentStatus status : values()) {
            if (status.dbValue.equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("Unknown incident status: " + value);
    }

    public static IncidentStatus parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Incident status is required");
        }
        try {
            return IncidentStatus.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid incident status: " + value);
        }
    }

    public boolean canTransitionTo(IncidentStatus target) {
        return ALLOWED.get(this).contains(target);
    }

    public Set<IncidentStatus> allowedNext() {
        return ALLOWED.get(this);
    }
}
