package com.obs.incident.service;

import com.obs.incident.api.dto.PatchIncidentRequest;
import com.obs.incident.api.error.ConflictException;
import com.obs.incident.api.error.UnprocessableEntityException;
import com.obs.incident.domain.IncidentEntity;
import com.obs.incident.domain.IncidentStatus;
import com.obs.incident.domain.Severity;
import com.obs.incident.repo.AlertRepository;
import com.obs.incident.repo.IncidentEventRepository;
import com.obs.incident.repo.IncidentLinkRepository;
import com.obs.incident.repo.IncidentRepository;
import com.obs.incident.repo.ServiceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IncidentServiceTest {

    private IncidentRepository incidentRepository;
    private IncidentEventRepository eventRepository;
    private IncidentLinkRepository linkRepository;
    private IncidentService service;

    @BeforeEach
    void setUp() {
        incidentRepository = mock(IncidentRepository.class);
        eventRepository = mock(IncidentEventRepository.class);
        linkRepository = mock(IncidentLinkRepository.class);
        service = new IncidentService(
                incidentRepository, eventRepository, linkRepository,
                mock(AlertRepository.class), mock(ServiceRepository.class));
    }

    private IncidentEntity incident(UUID id, IncidentStatus status) {
        return new IncidentEntity(id, "Checkout failing", "desc", Severity.CRITICAL, status,
                null, Instant.parse("2026-12-22T10:00:00Z"), null, null, null, null, null);
    }

    @Test
    void illegalTransitionIsRejectedWithoutUpdating() {
        UUID id = UUID.randomUUID();
        when(incidentRepository.findById(id)).thenReturn(Optional.of(incident(id, IncidentStatus.DETECTED)));

        PatchIncidentRequest request = new PatchIncidentRequest(
                "resolved", null, null, "Fixed", "alice");

        assertThatThrownBy(() -> service.update(id, request))
                .isInstanceOf(ConflictException.class);
        verify(incidentRepository, never()).update(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void resolvingRequiresResolutionSummary() {
        UUID id = UUID.randomUUID();
        when(incidentRepository.findById(id))
                .thenReturn(Optional.of(incident(id, IncidentStatus.INVESTIGATING)));

        PatchIncidentRequest request = new PatchIncidentRequest(
                "resolved", null, null, null, "alice");

        assertThatThrownBy(() -> service.update(id, request))
                .isInstanceOf(UnprocessableEntityException.class);
        verify(incidentRepository, never()).update(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void acknowledgeRecordsActorAndAppendsTimelineEvent() {
        UUID id = UUID.randomUUID();
        IncidentEntity detected = incident(id, IncidentStatus.DETECTED);
        IncidentEntity acknowledged = new IncidentEntity(
                id, detected.title(), detected.description(), detected.severity(),
                IncidentStatus.ACKNOWLEDGED, null, detected.createdAt(),
                Instant.now(), "alice", null, null, null);

        when(incidentRepository.findById(id))
                .thenReturn(Optional.of(detected), Optional.of(acknowledged));

        service.update(id, new PatchIncidentRequest("acknowledged", null, null, null, "alice"));

        ArgumentCaptor<IncidentEntity> captor = ArgumentCaptor.forClass(IncidentEntity.class);
        verify(incidentRepository).update(captor.capture());
        assertThat(captor.getValue().status()).isEqualTo(IncidentStatus.ACKNOWLEDGED);
        assertThat(captor.getValue().acknowledgedBy()).isEqualTo("alice");
        assertThat(captor.getValue().acknowledgedAt()).isNotNull();
        verify(eventRepository).append(eq(id), eq("status_change"), anyString(), eq("alice"), anyMap());
    }
}
