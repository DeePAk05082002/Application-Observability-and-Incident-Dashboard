package com.obs.incident.api.dto;

import com.obs.incident.domain.AlertEntity;
import com.obs.incident.domain.IncidentEntity;
import com.obs.incident.domain.IncidentEventEntity;
import com.obs.incident.domain.IncidentLinkEntity;

import java.util.List;

public record IncidentDetailResponse(
        IncidentEntity incident,
        String serviceName,
        List<AlertEntity> alerts,
        List<IncidentLinkEntity> links,
        List<IncidentEventEntity> events) {
}
