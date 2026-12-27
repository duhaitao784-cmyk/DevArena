package com.devarena.incident;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.devarena.common.exception.ApiException;
import jakarta.validation.constraints.Positive;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping("/api/v1/projects/{projectId}/incidents/review")
public class IncidentReviewController {

    private final IncidentReviewService reviews;

    public IncidentReviewController(IncidentReviewService reviews) {
        this.reviews = reviews;
    }

    @GetMapping
    public ResponseEntity<IncidentReview> review(@PathVariable @Positive long projectId,
                                                @RequestParam MultiValueMap<String, String> params) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reviews.review(projectId, anchor(params)));
    }

    @GetMapping("/document")
    public ResponseEntity<String> document(@PathVariable @Positive long projectId,
                                           @RequestParam MultiValueMap<String, String> params) {
        var review = reviews.review(projectId, anchor(params));
        var attachment = ContentDisposition.attachment().filename("project-" + projectId + "-incident-review.md").build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(new MediaType("text", "markdown", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, attachment.toString())
                .body(IncidentReviewDocument.render(review));
    }

    /** 不能把空值、重复或拼错的历史编号静默当作当前复盘。 */
    private static UUID anchor(MultiValueMap<String, String> params) {
        if (params.isEmpty()) {
            return null;
        }
        var ids = params.get("asOfRunId");
        if (params.size() != 1 || ids == null || ids.size() != 1) {
            throw ApiException.invalid("复盘仅接受一个 asOfRunId 参数");
        }
        String value = ids.getFirst();
        if (!value.matches("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")) {
            throw ApiException.invalid("请填写完整的演练报告编号");
        }
        return UUID.fromString(value);
    }
}
