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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Handles Alertmanager webhook deliveries idempotently:
 * deduplicates alerts on (fingerprint, starts_at), links firing alerts to an open
 * incident for the same service, auto-creates a DETECTED incident for critical alerts,
 * and records resolved events without auto-resolving incidents.
 */
@Service
public class AlertWebhookService {

    private final AlertRepository alertRepository;
    private final IncidentRepository incidentRepository;
    private final IncidentEventRepository eventRepository;
    private final IncidentLinkRepository linkRepository;
    private final ServiceRepository serviceRepository;

    public AlertWebhookService(AlertRepository alertRepository,
                               IncidentRepository incidentRepository,
                               IncidentEventRepository eventRepository,
                               IncidentLinkRepository linkRepository,
                               ServiceRepository serviceRepository) {
        this.alertRepository = alertRepository;
        this.incidentRepository = incidentRepository;
        this.eventRepository = eventRepository;
        this.linkRepository = linkRepository;
        this.serviceRepository = serviceRepository;
    }

    @Transactional
    public WebhookResult process(AlertmanagerPayload payload) {
        if (payload == null || payload.alerts() == null) {
            return new WebhookResult(0, 0, 0, 0, 0);
        }
        int processed = 0;
        int newAlerts = 0;
        int duplicates = 0;
        int newIncidents = 0;
        int resolvedEvents = 0;

        for (AlertmanagerAlert alert : payload.alerts()) {
            if (alert == null) {
                continue;
            }
            processed++;
            Map<String, String> labels = alert.labels() == null ? Map.of() : alert.labels();
            Map<String, String> annotations = alert.annotations() == null ? Map.of() : alert.annotations();

            String name = labels.getOrDefault("alertname", "UnknownAlert");
            String serviceName = labels.get("service");
            UUID serviceId = serviceName == null ? null
                    : serviceRepository.findByName(serviceName).map(ServiceEntity::id).orElse(null);
            Severity severity = Severity.fromAlertLabel(labels.get("severity"));
            Instant startsAt = alert.startsAt() != null ? alert.startsAt() : Instant.now();
            Instant endsAt = alert.endsAt();
            if (endsAt != null && endsAt.getEpochSecond() <= 0) {
                endsAt = null;
            }
            String rawStatus = alert.status() == null ? "firing" : alert.status().trim().toLowerCase(Locale.ROOT);
            String dbStatus = switch (rawStatus) {
                case "resolved" -> "resolved";
                case "acknowledged" -> "acknowledged";
                default -> "firing";
            };
            String fingerprint = alert.fingerprint() == null || alert.fingerprint().isBlank()
                    ? deriveFingerprint(name, serviceName, startsAt)
                    : alert.fingerprint();

            Map<String, Object> labelsJson = new LinkedHashMap<>(labels);
            Map<String, Object> annotationsJson = new LinkedHashMap<>(annotations);

            AlertRepository.UpsertResult upsert = alertRepository.upsert(
                    fingerprint, name, serviceId, severity.name(), dbStatus,
                    startsAt, endsAt, labelsJson, annotationsJson);
            UUID alertId = upsert.id();
            if (upsert.inserted()) {
                newAlerts++;
            } else {
                duplicates++;
            }

            if ("resolved".equals(dbStatus)) {
                for (IncidentEntity incident : incidentRepository.findOpenByAlertId(alertId)) {
                    if (!eventRepository.hasAlertResolvedEvent(incident.id(), alertId)) {
                        eventRepository.append(incident.id(), "alert_resolved",
                                "Alert " + name + " resolved", "system",
                                Map.of("alertId", alertId.toString(), "alertName", name));
                        resolvedEvents++;
                    }
                }
                continue;
            }
            if (!"firing".equals(dbStatus)) {
                continue;
            }

            String description = annotations.getOrDefault("summary",
                    annotations.getOrDefault("description", "Alert " + name));

            if (serviceId != null) {
                Optional<IncidentEntity> openIncident = incidentRepository.findOpenByService(serviceId);
                if (openIncident.isPresent()) {
                    linkAlertToExisting(openIncident.get(), alertId, name, severity);
                    continue;
                }
                if (severity == Severity.CRITICAL && upsert.inserted()) {
                    newIncidents++;
                    IncidentEntity created = createFromAlert(serviceId, serviceName, name, severity, description);
                    linkAlertToExisting(created, alertId, name, severity);
                }
            } else if (severity == Severity.CRITICAL && upsert.inserted()) {
                newIncidents++;
                IncidentEntity created = createFromAlert(null, null, name, severity, description);
                linkAlertToExisting(created, alertId, name, severity);
            }
        }

        return new WebhookResult(processed, newAlerts, duplicates, newIncidents, resolvedEvents);
    }

    private void linkAlertToExisting(IncidentEntity incident, UUID alertId, String alertName, Severity severity) {
        if (linkRepository.existsByIncidentAndAlert(incident.id(), alertId)) {
            return;
        }
        linkRepository.insert(incident.id(), null, null, null, alertId);
        eventRepository.append(incident.id(), "alert_linked",
                "Alert " + alertName + " linked (" + severity.name() + ")", "system",
                Map.of("alertId", alertId.toString(), "alertName", alertName, "severity", severity.name()));
    }

    private IncidentEntity createFromAlert(UUID serviceId, String serviceName, String alertName,
                                           Severity severity, String description) {
        String title = "[" + severity.name() + "] " + alertName + (serviceName == null ? "" : " on " + serviceName);
        IncidentEntity incident = new IncidentEntity(
                UUID.randomUUID(), title, description, severity, IncidentStatus.DETECTED,
                serviceId, Instant.now(), null, null, null, null, null);
        IncidentEntity saved = incidentRepository.insert(incident);
        eventRepository.append(saved.id(), "created",
                "Incident auto-created from critical alert " + alertName, "system",
                Map.of("alertName", alertName, "severity", severity.name()));
        return saved;
    }

    private String deriveFingerprint(String name, String service, Instant startsAt) {
        String seed = name + "|" + (service == null ? "" : service) + "|" + startsAt;
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)).toString().substring(0, 16);
    }
}
