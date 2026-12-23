package com.obs.incident.api;

import com.obs.incident.api.dto.ErrorGroupDetailResponse;
import com.obs.incident.api.dto.IngestErrorRequest;
import com.obs.incident.domain.ErrorGroupEntity;
import com.obs.incident.service.ErrorGroupService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/errors")
public class ErrorController {

    private final ErrorGroupService errorGroupService;

    public ErrorController(ErrorGroupService errorGroupService) {
        this.errorGroupService = errorGroupService;
    }

    @GetMapping
    public List<ErrorGroupEntity> list(@RequestParam(required = false) UUID serviceId,
                                       @RequestParam(required = false) String errorType,
                                       @RequestParam(required = false) String since) {
        Instant sinceInstant = null;
        if (since != null && !since.isBlank()) {
            try {
                sinceInstant = Instant.parse(since);
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("since must be an ISO-8601 instant");
            }
        }
        return errorGroupService.list(serviceId, errorType, sinceInstant);
    }

    @GetMapping("/{fingerprint}")
    public ErrorGroupDetailResponse detail(@PathVariable String fingerprint) {
        return errorGroupService.detail(fingerprint);
    }

    @PostMapping("/ingest")
    public ResponseEntity<ErrorGroupEntity> ingest(@Valid @RequestBody IngestErrorRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(errorGroupService.ingest(request));
    }
}
