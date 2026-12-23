package com.obs.incident.api;

import com.obs.incident.api.dto.CreateIncidentRequest;
import com.obs.incident.api.dto.IncidentDetailResponse;
import com.obs.incident.api.dto.NoteRequest;
import com.obs.incident.api.dto.PatchIncidentRequest;
import com.obs.incident.domain.IncidentEntity;
import com.obs.incident.domain.IncidentEventEntity;
import com.obs.incident.service.IncidentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/incidents")
public class IncidentController {

    private final IncidentService incidentService;

    public IncidentController(IncidentService incidentService) {
        this.incidentService = incidentService;
    }

    @GetMapping
    public List<IncidentEntity> list(@RequestParam(required = false) String status,
                                     @RequestParam(required = false) String severity,
                                     @RequestParam(required = false) UUID serviceId) {
        return incidentService.list(status, severity, serviceId);
    }

    @PostMapping
    public ResponseEntity<IncidentDetailResponse> create(@Valid @RequestBody CreateIncidentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(incidentService.create(request));
    }

    @GetMapping("/{id}")
    public IncidentDetailResponse get(@PathVariable UUID id) {
        return incidentService.get(id);
    }

    @PatchMapping("/{id}")
    public IncidentDetailResponse update(@PathVariable UUID id,
                                         @RequestBody PatchIncidentRequest request) {
        return incidentService.update(id, request);
    }

    @PostMapping("/{id}/notes")
    public ResponseEntity<IncidentEventEntity> addNote(@PathVariable UUID id,
                                                       @Valid @RequestBody NoteRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(incidentService.addNote(id, request));
    }

    @GetMapping("/{id}/timeline")
    public List<IncidentEventEntity> timeline(@PathVariable UUID id) {
        return incidentService.timeline(id);
    }
}
