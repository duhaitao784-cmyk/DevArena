package com.devarena.scoring;

import com.devarena.common.exception.ApiException;
import com.devarena.review.ProjectReviewService;
import jakarta.validation.constraints.Positive;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
public class ProjectScoreController {

    private final ProjectReviewService reviews;
    private final ProjectScoreEngine engine;

    public ProjectScoreController(ProjectReviewService reviews, ProjectScoreEngine engine) {
        this.reviews = reviews;
        this.engine = engine;
    }

    @GetMapping("/api/v1/projects/{projectId}/review/score")
    public ResponseEntity<ProjectScore> score(@PathVariable @Positive long projectId,
                                             @RequestParam MultiValueMap<String, String> params) {
        if (!params.isEmpty()) {
            throw ApiException.invalid("仅依据当前项目复盘评分，不接受查询参数");
        }
        var score = engine.evaluate(reviews.forScoring(projectId));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(score);
    }
}
