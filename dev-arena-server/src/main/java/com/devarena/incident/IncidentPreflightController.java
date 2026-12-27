package com.devarena.incident;

import jakarta.validation.constraints.Positive;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
public class IncidentPreflightController {

    private final IncidentPreflightService service;

    public IncidentPreflightController(IncidentPreflightService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/projects/{projectId}/incidents/preflight")
    public ResponseEntity<IncidentPreflight> check(@PathVariable @Positive long projectId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.check(projectId));
    }
}
