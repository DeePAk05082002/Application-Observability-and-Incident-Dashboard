package com.obs.incident.service;

import com.obs.incident.api.dto.ErrorGroupDetailResponse;
import com.obs.incident.api.dto.IngestErrorRequest;
import com.obs.incident.api.error.NotFoundException;
import com.obs.incident.domain.ErrorGroupEntity;
import com.obs.incident.domain.ServiceEntity;
import com.obs.incident.repo.ErrorGroupRepository;
import com.obs.incident.repo.ServiceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ErrorGroupService {

    private final ErrorGroupRepository errorGroupRepository;
    private final ServiceRepository serviceRepository;
    private final Fingerprinter fingerprinter;

    public ErrorGroupService(ErrorGroupRepository errorGroupRepository,
                             ServiceRepository serviceRepository,
                             Fingerprinter fingerprinter) {
        this.errorGroupRepository = errorGroupRepository;
        this.serviceRepository = serviceRepository;
        this.fingerprinter = fingerprinter;
    }

    @Transactional
    public ErrorGroupEntity ingest(IngestErrorRequest request) {
        ServiceEntity service = serviceRepository.findByName(request.service())
                .orElseThrow(() -> new NotFoundException("Service not found: " + request.service()));
        String operation = request.operation() == null ? "" : request.operation();
        String fingerprint = fingerprinter.fingerprint(
                request.service(), request.errorType(), operation, request.message());
        String normalized = fingerprinter.normalize(request.message());
        Instant seenAt = request.timestamp() != null ? request.timestamp() : Instant.now();
        return errorGroupRepository.upsert(
                fingerprint, service.id(), request.errorType(), normalized, seenAt, request.traceId());
    }

    public List<ErrorGroupEntity> list(UUID serviceId, String errorType, Instant since) {
        return errorGroupRepository.findAll(serviceId, errorType, since);
    }

    public ErrorGroupDetailResponse detail(String fingerprint) {
        ErrorGroupEntity group = errorGroupRepository.findByFingerprint(fingerprint)
                .orElseThrow(() -> new NotFoundException("Error group not found: " + fingerprint));
        String serviceName = group.serviceId() == null ? null
                : serviceRepository.findById(group.serviceId()).map(ServiceEntity::name).orElse(null);
        String logQuery = buildLogQuery(serviceName, group.sampleTraceId());
        return new ErrorGroupDetailResponse(group, serviceName, group.sampleTraceId(), logQuery);
    }

    private String buildLogQuery(String serviceName, String traceId) {
        String base = serviceName == null ? "{}" : "{service=\"" + serviceName + "\"}";
        if (traceId != null && !traceId.isBlank()) {
            return base + " |= \"" + traceId + "\"";
        }
        return base + " |= \"ERROR\"";
    }
}
