package com.devarena.review;

import com.devarena.agent.reviewer.ProjectFeedback;
import com.devarena.agent.reviewer.ProjectFeedback.Mode;
import com.devarena.agent.reviewer.ProjectReviewerAgent;
import com.devarena.common.exception.ApiException;
import com.devarena.execution.ExecutionMonitor;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.orchestration.AgentRegistry;
import com.devarena.scoring.ProjectScoreEngine;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Positive;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@RestController
@Profile("mysql")
public class ProjectFeedbackController {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private final ProjectReviewService reviews;
    private final ProjectScoreEngine engine;
    private final ProjectReviewerAgent reviewer;
    private final ExecutionMonitor monitor;
    private final ProjectReportHistory reports;

    public ProjectFeedbackController(ProjectReviewService reviews, ProjectScoreEngine engine,
                                     AgentRegistry agents, ExecutionMonitor monitor, ProjectReportHistory reports) {
        this.reviews = reviews;
        this.engine = engine;
        this.reviewer = agents.require(ProjectReviewerAgent.ROLE);
        this.monitor = monitor;
        this.reports = reports;
    }

    @PostMapping(path = "/api/v1/projects/{projectId}/review/feedback", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = {"application/json", "application/*+json"})
    public ProjectFeedback feedback(@PathVariable @Positive long projectId, @RequestBody byte[] body,
                                    @RequestParam MultiValueMap<String, String> params, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (!params.isEmpty()) {
            throw ApiException.invalid("项目评审不接受查询参数");
        }
        var mode = mode(body);
        return monitor.run(Operation.REVIEW_PROJECT, response, trace -> {
            // 只读取一次项目复盘。只读事务返回后再生成评语，不在模型等待期间占用数据库连接。
            var inputs = reviews.forFeedback(projectId);
            var review = inputs.review();
            trace.bind(projectId, null, null);
            var activity = trace.begin(ProjectReviewerAgent.ROLE, Operation.REVIEW_PROJECT);
            var context = new ProjectReviewerAgent.Context(engine.evaluate(review), mode, review.delivery(),
                    inputs.practice(), inputs.regression());
            var feedback = reviewer.execute(context, activity);
            if (feedback.status() == ProjectFeedback.Status.GENERATED) {
                reports.append(trace.id(), feedback);
                response.setHeader("X-Report-Id", trace.id());
                response.setHeader(HttpHeaders.LOCATION, ProjectReport.path(projectId, trace.id()));
            }
            return feedback;
        });
    }

    public record SaveFailure(String code, String message, String reportId, ProjectFeedback feedback) {
    }

    // 保存异常先由执行监控记为失败，同时保留已完成的评审，避免调用者为取回结果再次付费。
    @ExceptionHandler(ProjectReportHistory.SaveFailed.class)
    ResponseEntity<SaveFailure> saveFailed(ProjectReportHistory.SaveFailed ex) {
        return ResponseEntity.status(ex.status()).body(
                new SaveFailure(ex.error().code(), ex.getMessage(), ex.reportId, ex.feedback));
    }

    /** 模型调用可能计费。只接受空对象或唯一的显式模式，拒绝重复字段、隐式转换和后续文档。 */
    private static Mode mode(byte[] body) {
        try {
            var input = JSON.readTree(body);
            if (input.isObject()) {
                if (input.isEmpty()) {
                    return Mode.DEMO;
                }
                if (input.size() == 1 && input.path("mode").isString()) {
                    return Mode.valueOf(input.get("mode").asString());
                }
            }
        } catch (JacksonException | IllegalArgumentException ex) {
            // 响应不回显提交的内容。
        }
        throw ApiException.invalid("请提交空对象或仅包含 mode 的对象，模式为 DEMO 或 LIVE");
    }
}
