package com.devarena.review;

import java.util.Set;

import com.devarena.common.exception.ApiException;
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
@RequestMapping("/api/v1/projects/{projectId}/review")
public class ProjectReviewController {

    private final ProjectReviewService reviews;
    private final ProjectTimeline timeline;

    public ProjectReviewController(ProjectReviewService reviews, ProjectTimeline timeline) {
        this.reviews = reviews;
        this.timeline = timeline;
    }

    @GetMapping
    public ResponseEntity<ProjectReview> review(@PathVariable @Positive long projectId,
                                               @RequestParam MultiValueMap<String, String> params) {
        if (!params.isEmpty()) {
            throw ApiException.invalid("项目概览仅展示当前状态，不接受查询参数");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reviews.review(projectId));
    }

    @GetMapping("/events")
    public ResponseEntity<ProjectEvent.Page> events(@PathVariable @Positive long projectId,
                                                    @RequestParam(required = false) ProjectEvent.Type type,
                                                    @RequestParam(required = false) String after,
                                                    @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit,
                                                    @RequestParam MultiValueMap<String, String> params) {
        if (!Set.of("type", "after", "limit").containsAll(params.keySet())
                || params.values().stream().anyMatch(values -> values.size() != 1 || values.getFirst().isBlank())) {
            throw ApiException.invalid("时间线仅接受 type、after 和 limit，每项只能提供一个非空值");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(timeline.page(projectId, type, after, limit));
    }
}
