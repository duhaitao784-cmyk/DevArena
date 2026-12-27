package com.devarena.review;

import java.util.Set;
import java.util.UUID;

import com.devarena.agent.reviewer.ProjectFeedback.Mode;
import com.devarena.common.exception.ApiException;
import com.devarena.scoring.ProjectScore.Status;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping("/api/v1/projects/{projectId}/review/reports")
public class ProjectReportController {

    private final ProjectReportHistory history;

    public ProjectReportController(ProjectReportHistory history) {
        this.history = history;
    }

    @GetMapping
    public ResponseEntity<ProjectReport.Page> list(@PathVariable @Positive long projectId,
                                                   @RequestParam(required = false) Mode mode,
                                                   @RequestParam(required = false) Status status,
                                                   @RequestParam(required = false) String after,
                                                   @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
                                                   @RequestParam MultiValueMap<String, String> params) {
        if (!Set.of("mode", "status", "after", "limit").containsAll(params.keySet())
                || params.values().stream().anyMatch(values -> values.size() != 1 || values.getFirst().isBlank())) {
            throw ApiException.invalid("报告列表仅接受 mode、status、after 和 limit，每项只能提供一个非空值");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(history.page(projectId, mode, status, id(after), limit));
    }

    @GetMapping({"/latest", "/{reportId}"})
    public ResponseEntity<ProjectReport> detail(@PathVariable @Positive long projectId,
                                                @PathVariable(required = false) String reportId,
                                                @RequestParam MultiValueMap<String, String> params) {
        if (!params.isEmpty()) {
            throw ApiException.invalid("报告详情不接受查询参数");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(history.detail(projectId, id(reportId)));
    }

    private static UUID id(String value) {
        if (value == null) {
            return null;
        }
        try {
            var id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException ex) {
            // 不接受 UUID.fromString 允许的短写形式，也不把空白编号解释为最新一份。
        }
        throw ApiException.invalid("请使用完整的评审报告编号");
    }
}
