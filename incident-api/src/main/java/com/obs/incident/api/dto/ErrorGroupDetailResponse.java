package com.obs.incident.api.dto;

import com.obs.incident.domain.ErrorGroupEntity;

public record ErrorGroupDetailResponse(
        ErrorGroupEntity group,
        String serviceName,
        String traceId,
        String logQuery) {
}
