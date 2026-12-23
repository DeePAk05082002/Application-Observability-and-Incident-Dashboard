package com.obs.incident.api.dto;

import java.util.List;

public record AlertmanagerPayload(List<AlertmanagerAlert> alerts) {
}
