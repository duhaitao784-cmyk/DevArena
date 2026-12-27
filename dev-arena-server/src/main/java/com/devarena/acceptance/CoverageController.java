package com.devarena.acceptance;

import java.util.List;
import java.util.UUID;

import com.devarena.acceptance.RequirementCaseService.Mapping;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping(value = "/api/v1/projects/{projectId}",
        produces = {"application/json", "application/*+json"})
public class CoverageController {

    private static final String CASES = "/requirements/{requirementId}/acceptance-cases";

    private final RequirementCaseService mappings;
    private final CoverageService coverage;

    public CoverageController(RequirementCaseService mappings, CoverageService coverage) {
        this.mappings = mappings;
        this.coverage = coverage;
    }

    public record ReplaceRequest(
            @NotNull(message = "请提供需求版本") @Positive(message = "需求版本必须为正数") Integer requirementVersion,
            @NotBlank(message = "请提供套件版本") @Size(max = 64, message = "套件版本过长") String suiteVersion,
            @NotNull(message = "请提供关联版本") @PositiveOrZero(message = "关联版本不能为负数") Integer mappingVersion,
            @NotNull(message = "请提供用例列表，清空时使用空数组") @Size(max = 100, message = "用例数量过多")
            List<@NotBlank(message = "用例编号不能为空") @Size(max = 64, message = "用例编号过长") String> caseIds) {
        @JsonAnySetter
        void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("用例关联只接受需求版本、套件版本、关联版本和用例编号");
        }
    }

    @GetMapping(CASES)
    public ResponseEntity<Mapping> get(@PathVariable @Positive long projectId,
                                       @PathVariable @Positive long requirementId) {
        return ok(mappings.get(projectId, requirementId));
    }

    @PutMapping(CASES)
    public ResponseEntity<Mapping> replace(@PathVariable @Positive long projectId,
                                           @PathVariable @Positive long requirementId,
                                           @Valid @RequestBody ReplaceRequest request) {
        return ok(mappings.replace(projectId, requirementId, request.requirementVersion(), request.suiteVersion(),
                request.mappingVersion(), request.caseIds()));
    }

    @GetMapping("/acceptance/coverage")
    public ResponseEntity<CoverageReport> current(@PathVariable @Positive long projectId) {
        return ok(coverage.current(projectId));
    }

    @GetMapping("/acceptance/runs/{runId}/coverage")
    public ResponseEntity<CoverageReport> historical(@PathVariable @Positive long projectId,
                                                    @PathVariable UUID runId) {
        return ok(coverage.historical(projectId, runId));
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
