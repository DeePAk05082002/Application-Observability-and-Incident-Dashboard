package com.obs.incident.service;

import com.obs.incident.api.dto.CreateIncidentRequest;
import com.obs.incident.api.dto.IncidentDetailResponse;
import com.obs.incident.api.dto.NoteRequest;
import com.obs.incident.api.dto.PatchIncidentRequest;
import com.obs.incident.api.error.ConflictException;
import com.obs.incident.api.error.NotFoundException;
import com.obs.incident.api.error.UnprocessableEntityException;
import com.obs.incident.domain.IncidentEntity;
import com.obs.incident.domain.IncidentEventEntity;
import com.obs.incident.domain.IncidentStatus;
import com.obs.incident.domain.ServiceEntity;
import com.obs.incident.domain.Severity;
import com.obs.incident.repo.AlertRepository;
import com.obs.incident.repo.IncidentEventRepository;
import com.obs.incident.repo.IncidentLinkRepository;
import com.obs.incident.repo.IncidentRepository;
import com.obs.incident.repo.ServiceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class IncidentService {

    private final IncidentRepository incidentRepository;
    private final IncidentEventRepository eventRepository;
    private final IncidentLinkRepository linkRepository;
    private final AlertRepository alertRepository;
    private final ServiceRepository serviceRepository;

    public IncidentService(IncidentRepository incidentRepository,
                           IncidentEventRepository eventRepository,
                           IncidentLinkRepository linkRepository,
                           AlertRepository alertRepository,
                           ServiceRepository serviceRepository) {
        this.incidentRepository = incidentRepository;
        this.eventRepository = eventRepository;
        this.linkRepository = linkRepository;
        this.alertRepository = alertRepository;
        this.serviceRepository = serviceRepository;
    }

    public List<IncidentEntity> list(String status, String severity, UUID serviceId) {
        return incidentRepository.findAll(status, severity, serviceId);
    }

    public IncidentDetailResponse get(UUID id) {
        IncidentEntity incident = incidentRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Incident not found: " + id));
        String serviceName = incident.serviceId() == null ? null
                : serviceRepository.findById(incident.serviceId()).map(ServiceEntity::name).orElse(null);
        return new IncidentDetailResponse(
                incident,
                serviceName,
                alertRepository.findLinkedToIncident(id),
                linkRepository.findByIncidentId(id),
                eventRepository.findByIncidentId(id));
    }

    @Transactional
    public IncidentDetailResponse create(CreateIncidentRequest request) {
        Severity severity = Severity.parse(request.severity());
        ServiceEntity service = serviceRepository.findById(request.serviceId())
                .orElseThrow(() -> new NotFoundException("Service not found: " + request.serviceId()));

        IncidentEntity incident = new IncidentEntity(
                UUID.randomUUID(),
                request.title().trim(),
                request.description(),
                severity,
                IncidentStatus.DETECTED,
                service.id(),
                Instant.now(),
                null, null, null, null, null);
        IncidentEntity saved = incidentRepository.insert(incident);

        eventRepository.append(saved.id(), "created", "Incident created: " + saved.title(),
                "operator", Map.of("severity", severity.name()));

        int links = 0;
        if (request.traceIds() != null) {
            for (String traceId : request.traceIds()) {
                if (traceId != null && !traceId.isBlank()) {
                    linkRepository.insert(saved.id(), traceId.trim(), null, null, null);
                    links++;
                }
            }
        }
        if (request.errorFingerprints() != null) {
            for (String fingerprint : request.errorFingerprints()) {
                if (fingerprint != null && !fingerprint.isBlank()) {
                    linkRepository.insert(saved.id(), null, null, fingerprint.trim(), null);
                    links++;
                }
            }
        }
        if (links > 0) {
            eventRepository.append(saved.id(), "link",
                    "Linked " + links + " telemetry reference(s)", "operator", Map.of());
        }
        return get(saved.id());
    }

    @Transactional
    public IncidentDetailResponse update(UUID id, PatchIncidentRequest request) {
        IncidentEntity current = incidentRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Incident not found: " + id));
        String actor = request.actor() == null || request.actor().isBlank()
                ? "operator" : request.actor().trim();

        Severity newSeverity = request.severity() != null
                ? Severity.parse(request.severity()) : current.severity();
        IncidentStatus newStatus = current.status();
        Instant acknowledgedAt = current.acknowledgedAt();
        String acknowledgedBy = current.acknowledgedBy();
        Instant resolvedAt = current.resolvedAt();
        String resolutionSummary = request.resolutionSummary() != null
                ? request.resolutionSummary() : current.resolutionSummary();
        String assignedTo = request.assignedTo() != null
                ? request.assignedTo() : current.assignedTo();

        boolean statusChanged = false;
        if (request.status() != null) {
            IncidentStatus target = IncidentStatus.parse(request.status());
            if (target != current.status()) {
                if (!current.status().canTransitionTo(target)) {
                    throw new ConflictException(
                            "Illegal status transition " + current.status().dbValue() + " -> " + target.dbValue(),
                            Map.of(
                                    "from", current.status().dbValue(),
                                    "to", target.dbValue(),
                                    "allowed", current.status().allowedNext().stream()
                                            .map(IncidentStatus::dbValue).toList()));
                }
                if (target == IncidentStatus.RESOLVED
                        && (resolutionSummary == null || resolutionSummary.isBlank())) {
                    throw new UnprocessableEntityException("resolutionSummary is required to resolve an incident");
                }
                if (target == IncidentStatus.ACKNOWLEDGED) {
                    acknowledgedAt = Instant.now();
                    acknowledgedBy = actor;
                }
                if (target == IncidentStatus.RESOLVED) {
                    resolvedAt = Instant.now();
                }
                newStatus = target;
                statusChanged = true;
            }
        }

        IncidentEntity updated = new IncidentEntity(
                current.id(), current.title(), current.description(), newSeverity, newStatus,
                current.serviceId(), current.createdAt(), acknowledgedAt, acknowledgedBy,
                resolvedAt, assignedTo, resolutionSummary);
        incidentRepository.update(updated);

        if (statusChanged) {
            eventRepository.append(id, "status_change",
                    current.status().dbValue() + " -> " + newStatus.dbValue(), actor,
                    Map.of("from", current.status().dbValue(), "to", newStatus.dbValue()));
        }
        if (newSeverity != current.severity()) {
            eventRepository.append(id, "severity_change",
                    "Severity " + current.severity().name() + " -> " + newSeverity.name(), actor,
                    Map.of("from", current.severity().name(), "to", newSeverity.name()));
        }
        if (!Objects.equals(assignedTo, current.assignedTo()) && assignedTo != null) {
            eventRepository.append(id, "assignment", "Assigned to " + assignedTo, actor,
                    Map.of("assignedTo", assignedTo));
        }
        if (statusChanged && newStatus == IncidentStatus.RESOLVED) {
            eventRepository.append(id, "resolution", resolutionSummary, actor,
                    Map.of("resolvedAt", String.valueOf(resolvedAt)));
        } else if (!statusChanged && !Objects.equals(resolutionSummary, current.resolutionSummary())
                && resolutionSummary != null) {
            eventRepository.append(id, "resolution_update", "Resolution summary updated", actor, Map.of());
        }
        return get(id);
    }

    @Transactional
    public IncidentEventEntity addNote(UUID id, NoteRequest request) {
        if (incidentRepository.findById(id).isEmpty()) {
            throw new NotFoundException("Incident not found: " + id);
        }
        String actor = request.actor() == null || request.actor().isBlank()
                ? "operator" : request.actor().trim();
        return eventRepository.append(id, "note", request.message().trim(), actor, Map.of());
    }

    public List<IncidentEventEntity> timeline(UUID id) {
        if (incidentRepository.findById(id).isEmpty()) {
            throw new NotFoundException("Incident not found: " + id);
        }
        return eventRepository.findByIncidentId(id);
    }
}
