package com.obs.incident.service;

import com.obs.incident.api.dto.ServiceDetailResponse;
import com.obs.incident.api.dto.ServiceSummary;
import com.obs.incident.api.error.NotFoundException;
import com.obs.incident.domain.AlertEntity;
import com.obs.incident.domain.ServiceEntity;
import com.obs.incident.repo.AlertRepository;
import com.obs.incident.repo.ErrorGroupRepository;
import com.obs.incident.repo.IncidentRepository;
import com.obs.incident.repo.ServiceRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;

/**
 * Computes service health using explicit, documented conditions:
 * <ul>
 *   <li>UNAVAILABLE: Prometheus {@code up == 0} or a firing {@code ServiceDown} alert.</li>
 *   <li>DEGRADED: any firing alert, error rate > 5% or p95 latency > 1s.</li>
 *   <li>HEALTHY: otherwise.</li>
 * </ul>
 */
@Service
public class ServiceOverviewService {

    private static final double ERROR_RATE_THRESHOLD = 0.05;
    private static final double P95_LATENCY_THRESHOLD_SECONDS = 1.0;

    private final ServiceRepository serviceRepository;
    private final AlertRepository alertRepository;
    private final IncidentRepository incidentRepository;
    private final ErrorGroupRepository errorGroupRepository;
    private final PrometheusClient prometheusClient;

    public ServiceOverviewService(ServiceRepository serviceRepository,
                                  AlertRepository alertRepository,
                                  IncidentRepository incidentRepository,
                                  ErrorGroupRepository errorGroupRepository,
                                  PrometheusClient prometheusClient) {
        this.serviceRepository = serviceRepository;
        this.alertRepository = alertRepository;
        this.incidentRepository = incidentRepository;
        this.errorGroupRepository = errorGroupRepository;
        this.prometheusClient = prometheusClient;
    }

    public List<ServiceSummary> list() {
        return serviceRepository.findAll().stream().map(this::summarize).toList();
    }

    public ServiceDetailResponse detail(UUID serviceId) {
        ServiceEntity service = serviceRepository.findById(serviceId)
                .orElseThrow(() -> new NotFoundException("Service not found: " + serviceId));
        return new ServiceDetailResponse(
                summarize(service),
                alertRepository.findByFilters(null, null, serviceId),
                incidentRepository.findAll(null, null, serviceId),
                errorGroupRepository.findAll(serviceId, null, null));
    }

    private ServiceSummary summarize(ServiceEntity service) {
        List<AlertEntity> firingAlerts = alertRepository.findFiringByService(service.id());
        long openIncidents = incidentRepository.countOpenByService(service.id());

        OptionalDouble errorRate = prometheusClient.errorRate(service.name());
        OptionalDouble p95 = prometheusClient.p95LatencySeconds(service.name());
        OptionalDouble up = prometheusClient.up(service.name());
        Instant lastTelemetryAt = prometheusClient.lastTelemetry(service.name()).orElse(null);

        boolean available = up.isEmpty() || up.getAsDouble() >= 1.0;
        boolean serviceDownAlert = firingAlerts.stream()
                .anyMatch(alert -> alert.name() != null && alert.name().equalsIgnoreCase("ServiceDown"));

        String health;
        if (!available || serviceDownAlert) {
            health = "UNAVAILABLE";
        } else if (!firingAlerts.isEmpty()
                || (errorRate.isPresent() && errorRate.getAsDouble() > ERROR_RATE_THRESHOLD)
                || (p95.isPresent() && p95.getAsDouble() > P95_LATENCY_THRESHOLD_SECONDS)) {
            health = "DEGRADED";
        } else {
            health = "HEALTHY";
        }

        return new ServiceSummary(
                service.id(),
                service.name(),
                service.environment(),
                service.description(),
                health,
                firingAlerts.size(),
                openIncidents,
                lastTelemetryAt,
                errorRate.isPresent() ? errorRate.getAsDouble() : null,
                p95.isPresent() ? p95.getAsDouble() : null,
                available);
    }
}
