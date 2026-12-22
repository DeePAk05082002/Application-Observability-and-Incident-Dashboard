package com.obs.incident.api;

import com.obs.incident.api.dto.ServiceDetailResponse;
import com.obs.incident.api.dto.ServiceSummary;
import com.obs.incident.service.ServiceOverviewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/services")
public class ServiceController {

    private final ServiceOverviewService serviceOverviewService;

    public ServiceController(ServiceOverviewService serviceOverviewService) {
        this.serviceOverviewService = serviceOverviewService;
    }

    @GetMapping
    public List<ServiceSummary> list() {
        return serviceOverviewService.list();
    }

    @GetMapping("/{id}")
    public ServiceDetailResponse get(@PathVariable UUID id) {
        return serviceOverviewService.detail(id);
    }
}
