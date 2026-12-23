package com.obs.incident.service;

import com.obs.incident.api.dto.AlertmanagerAlert;
import com.obs.incident.api.dto.AlertmanagerPayload;
import com.obs.incident.api.dto.WebhookResult;
import com.obs.incident.domain.IncidentEntity;
import com.obs.incident.domain.IncidentStatus;
import com.obs.incident.domain.ServiceEntity;
import com.obs.incident.domain.Severity;
import com.obs.incident.repo.AlertRepository;
import com.obs.incident.repo.IncidentEventRepository;
import com.obs.incident.repo.IncidentLinkRepository;
import com.obs.incident.repo.IncidentRepository;
import com.obs.incident.repo.ServiceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AlertWebhookServiceTest {

    private AlertRepository alertRepository;
    private IncidentRepository incidentRepository;
    private IncidentEventRepository eventRepository;
    private IncidentLinkRepository linkRepository;
    private ServiceRepository serviceRepository;
    private AlertWebhookService service;
    private ServiceEntity gateway;

    @BeforeEach
    void setUp() {
        alertRepository = mock(AlertRepository.class);
        incidentRepository = mock(IncidentRepository.class);
        eventRepository = mock(IncidentEventRepository.class);
        linkRepository = mock(IncidentLinkRepository.class);
        serviceRepository = mock(ServiceRepository.class);
        service = new AlertWebhookService(
                alertRepository, incidentRepository, eventRepository, linkRepository, serviceRepository);
        gateway = new ServiceEntity(UUID.randomUUID(), "gateway", "local", "desc",
                Instant.now(), Instant.now());
        when(serviceRepository.findByName("gateway")).thenReturn(Optional.of(gateway));
    }

    private AlertmanagerPayload payload(String status, String severity) {
        AlertmanagerAlert alert = new AlertmanagerAlert(
                status, "fp-1", Instant.parse("2026-12-22T10:00:00Z"), null,
                Map.of("alertname", "HighErrorRate", "service", "gateway", "severity", severity),
                Map.of("summary", "High error rate on gateway"));
        return new AlertmanagerPayload(List.of(alert));
    }

    @Test
    void duplicateFiringAlertDoesNotCreateIncident() {
        UUID alertId = UUID.randomUUID();
        when(alertRepository.upsert(any(), any(), any(), any(), any(), any(), any(), anyMap(), anyMap()))
                .thenReturn(new AlertRepository.UpsertResult(alertId, false));

        WebhookResult result = service.process(payload("firing", "critical"));

        assertThat(result.processed()).isEqualTo(1);
        assertThat(result.newAlerts()).isZero();
        assertThat(result.duplicates()).isEqualTo(1);
        assertThat(result.newIncidents()).isZero();
        verify(incidentRepository, never()).insert(any());
    }

    @Test
    void criticalFiringAlertCreatesIncidentAndLinksAlert() {
        UUID alertId = UUID.randomUUID();
        UUID incidentId = UUID.randomUUID();
        IncidentEntity saved = new IncidentEntity(
                incidentId, "[CRITICAL] HighErrorRate on gateway", "High error rate on gateway",
                Severity.CRITICAL, IncidentStatus.DETECTED, gateway.id(), Instant.now(),
                null, null, null, null, null);

        when(alertRepository.upsert(any(), any(), any(), any(), any(), any(), any(), anyMap(), anyMap()))
                .thenReturn(new AlertRepository.UpsertResult(alertId, true));
        when(incidentRepository.findOpenByService(gateway.id())).thenReturn(Optional.empty());
        when(incidentRepository.insert(any())).thenReturn(saved);
        when(linkRepository.existsByIncidentAndAlert(incidentId, alertId)).thenReturn(false);

        WebhookResult result = service.process(payload("firing", "critical"));

        assertThat(result.newAlerts()).isEqualTo(1);
        assertThat(result.newIncidents()).isEqualTo(1);
        verify(linkRepository).insert(incidentId, null, null, null, alertId);
        verify(eventRepository).append(eq(incidentId), eq("created"), anyString(), eq("system"), anyMap());
        verify(eventRepository).append(eq(incidentId), eq("alert_linked"), anyString(), eq("system"), anyMap());
    }

    @Test
    void resolvedAlertAppendsEventWithoutResolvingIncident() {
        UUID alertId = UUID.randomUUID();
        UUID incidentId = UUID.randomUUID();
        IncidentEntity open = new IncidentEntity(
                incidentId, "Incident", "desc", Severity.CRITICAL, IncidentStatus.INVESTIGATING,
                gateway.id(), Instant.now(), null, null, null, null, null);

        when(alertRepository.upsert(any(), any(), any(), any(), any(), any(), any(), anyMap(), anyMap()))
                .thenReturn(new AlertRepository.UpsertResult(alertId, false));
        when(incidentRepository.findOpenByAlertId(alertId)).thenReturn(List.of(open));
        when(eventRepository.hasAlertResolvedEvent(incidentId, alertId)).thenReturn(false);

        WebhookResult result = service.process(payload("resolved", "critical"));

        assertThat(result.resolvedEvents()).isEqualTo(1);
        verify(eventRepository).append(eq(incidentId), eq("alert_resolved"), anyString(), eq("system"), anyMap());
        verify(incidentRepository, never()).update(any());
    }
}
