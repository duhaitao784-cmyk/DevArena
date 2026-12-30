package com.devarena.acceptance;

import java.util.List;
import java.util.UUID;

import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Status;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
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
@RequestMapping(value = "/api/v1/projects/{projectId}/acceptance",
        produces = {"application/json", "application/*+json"})
public class AcceptanceController {

    public record RunRequest(
            @NotNull(message = "请提供当前接入版本") @PositiveOrZero(message = "接入版本不能为负数") Integer version,
            @PositiveOrZero(message = "规则来源编号不能为负数") Long ruleChangeId) {
        @JsonAnySetter
        void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("验收只接受接入版本和预览过的规则来源编号");
        }
    }

    public record SaveFailure(String code, String message, AcceptanceReport report) {
    }

    private final AcceptanceService service;
    private final AcceptanceHistory history;
    private final AcceptanceInputs inputs;

    public AcceptanceController(AcceptanceService service, AcceptanceHistory history, AcceptanceInputs inputs) {
        this.service = service;
        this.history = history;
        this.inputs = inputs;
    }

    @GetMapping("/plan")
    public ResponseEntity<AcceptanceInputs.Preview> plan(@PathVariable @Positive long projectId) {
        return ok(inputs.preview(projectId));
    }

    @PostMapping("/run")
    public ResponseEntity<?> run(@PathVariable @Positive long projectId, @Valid @RequestBody RunRequest request) {
        var result = service.run(projectId, request.version(), request.ruleChangeId());
        if (!result.stored()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore())
                    .body(new SaveFailure("ACCEPTANCE_SAVE_FAILED",
                            "验收已执行，无法确认报告已保存。请保留本次结果并按 runId 查询，避免重复执行", result.report()));
        }
        return ok(result.report());
    }

    @GetMapping("/runs")
    public ResponseEntity<List<AcceptanceSummary>> list(
            @PathVariable @Positive long projectId,
            @RequestParam(required = false) Status status,
            @RequestParam(required = false) CleanupStatus cleanupStatus,
            @RequestParam(required = false) @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._+-]{0,63}") String applicationVersion,
            @RequestParam(defaultValue = "0") @Min(0) int offset,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit) {
        return ok(history.list(projectId, status, cleanupStatus, applicationVersion, offset, limit));
    }

    @GetMapping("/runs/{runId}")
    public ResponseEntity<AcceptanceReport> detail(@PathVariable @Positive long projectId, @PathVariable UUID runId) {
        return ok(history.detail(projectId, runId));
    }

    @GetMapping("/runs/compare")
    public ResponseEntity<AcceptanceComparison> compare(@PathVariable @Positive long projectId,
                                                        @RequestParam UUID fromRunId, @RequestParam UUID toRunId) {
        return ok(history.compare(projectId, fromRunId, toRunId));
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
