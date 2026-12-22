package com.obs.incident.api.dto;

import com.obs.incident.domain.AlertEntity;
import com.obs.incident.domain.ErrorGroupEntity;
import com.obs.incident.domain.IncidentEntity;

import java.util.List;

public record ServiceDetailResponse(
        ServiceSummary service,
        List<AlertEntity> alerts,
        List<IncidentEntity> incidents,
        List<ErrorGroupEntity> errorGroups) {
}
