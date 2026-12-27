package com.devarena.incident;

import java.util.List;
import java.util.UUID;

import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.incident.IncidentReport.Status;
import com.devarena.incident.IncidentRunMapper.Summary;
import com.devarena.scenario.model.Scenario;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping(value = "/api/v1/projects/{projectId}/incidents",
        produces = {"application/json", "application/*+json"})
public class IncidentRunController {

    private final IncidentRunService service;
    private final IncidentHistory history;

    public IncidentRunController(IncidentRunService service, IncidentHistory history) {
        this.service = service;
        this.history = history;
    }

    public record RunRequest(
            @NotNull(message = "请提供接入版本") @PositiveOrZero(message = "接入版本不能为负数") Integer integrationVersion,
            @NotNull(message = "请提供演练目录版本") @Positive(message = "演练目录版本必须为正数") Integer catalogRevision,
            @NotNull(message = "请提供预检参考的验收编号") UUID acceptanceRunId) {
        @JsonAnySetter
        void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("只接受接入版本、演练目录版本和验收编号");
        }
    }

    public record SaveFailure(String code, String message, IncidentReport report) {
    }

    @PostMapping("/{incidentId}/run")
    public ResponseEntity<?> run(@PathVariable @Positive long projectId,
                                 @PathVariable @Size(max = 64) @Pattern(regexp = Scenario.ID_PATTERN) String incidentId,
                                 @Valid @RequestBody RunRequest request) {
        var result = service.run(projectId, incidentId, request.integrationVersion(),
                request.catalogRevision(), request.acceptanceRunId());
        if (!result.stored()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore())
                    .body(new SaveFailure("INCIDENT_SAVE_FAILED",
                            "演练已经执行，无法确认报告已保存。请保留本次结果并按 runId 核对，避免重复执行", result.report()));
        }
        return ok(result.report());
    }

    @GetMapping("/runs")
    public ResponseEntity<List<Summary>> list(
            @PathVariable @Positive long projectId,
            @RequestParam(required = false) @Size(max = 64) @Pattern(regexp = Scenario.ID_PATTERN) String incidentId,
            @RequestParam(required = false) Status status,
            @RequestParam(required = false) CleanupStatus cleanupStatus,
            @RequestParam(defaultValue = "0") @Min(0) int offset,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit) {
        return ok(history.list(projectId, incidentId, status, cleanupStatus, offset, limit));
    }

    @GetMapping("/runs/{runId}")
    public ResponseEntity<IncidentReport> detail(@PathVariable @Positive long projectId, @PathVariable UUID runId) {
        return ok(history.detail(projectId, runId));
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
