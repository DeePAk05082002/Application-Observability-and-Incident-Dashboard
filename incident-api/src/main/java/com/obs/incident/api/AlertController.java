package com.obs.incident.api;

import com.obs.incident.domain.AlertEntity;
import com.obs.incident.domain.Severity;
import com.obs.incident.repo.AlertRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final AlertRepository alertRepository;

    public AlertController(AlertRepository alertRepository) {
        this.alertRepository = alertRepository;
    }

    @GetMapping
    public List<AlertEntity> list(@RequestParam(required = false) String status,
                                  @RequestParam(required = false) String severity,
                                  @RequestParam(required = false) UUID serviceId) {
        String normalizedSeverity = severity == null || severity.isBlank()
                ? null : Severity.parse(severity).name();
        return alertRepository.findByFilters(status, normalizedSeverity, serviceId);
    }
}
