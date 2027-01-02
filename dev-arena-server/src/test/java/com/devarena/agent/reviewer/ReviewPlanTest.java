package com.devarena.agent.reviewer;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Status;
import com.devarena.acceptance.AcceptanceSummary;
import com.devarena.agent.reviewer.ProjectFeedback.Mode;
import com.devarena.agent.reviewer.ProjectFeedback.NextStep;
import com.devarena.agent.reviewer.ProjectFeedback.Strength;
import com.devarena.clienttask.ClientTask.Stage;
import com.devarena.clienttask.DeliveryReceipt;
import com.devarena.clienttask.DeliveryReview;
import com.devarena.clienttask.RegressionChecklist.Summary;
import com.devarena.clienttask.RegressionNotebook;
import com.devarena.common.exception.ApiException;
import com.devarena.execution.model.ExecutionSummary;
import com.devarena.incident.IncidentReview;
import com.devarena.project.entity.Project;
import com.devarena.project.vo.ProjectResponse;
import com.devarena.review.ProjectReview;
import com.devarena.review.ProjectReview.Changes;
import com.devarena.review.ProjectReview.Coverage;
import com.devarena.review.ProjectReview.Incidents;
import com.devarena.review.ProjectReview.Interviews;
import com.devarena.review.ProjectReview.Requirements;
import com.devarena.review.ProjectReview.State;
import com.devarena.review.ProjectReview.Verification;
import com.devarena.scoring.ProjectScore;
import com.devarena.scoring.ProjectScoreEngine;
import com.devarena.scoring.ScoringRules.Metric;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewPlanTest {

    private static final ProjectResponse PROJECT = new ProjectResponse(7, "未公开的项目名称", "study-room", 2,
            Project.Status.ACTIVE, Instant.EPOCH, Instant.EPOCH);
    private static final Interviews ANALYZED = new Interviews(1, 1, 1, 0);
    private static final Requirements CONFIRMED = new Requirements(1, 0, 1, 0, 1);
    private static final Changes NONE = new Changes(0, 0, 0, 0);
    private static final Coverage COVERED = new Coverage(1, 1, BigDecimal.valueOf(100), 1, 0, 0, 0, 0, null);
    private static final AcceptanceSummary PASS = acceptance(Status.PASSED, 15, 0, 0, CleanupStatus.VERIFIED);
    private static final Incidents COMPLETE = new Incidents(IncidentReview.Status.PASSED, "acc", 1, "drill",
            4, 3, 3, 0, 0, 0, 3, 0);
    private static ProjectScoreEngine engine;

    @BeforeAll
    static void setup() throws IOException {
        engine = new ProjectScoreEngine();
    }

    private static AcceptanceSummary acceptance(Status state, int passed, int failed, int blocked, CleanupStatus cleanup) {
        return new AcceptanceSummary("acc", 7, 2, "private-version", "study-room", 2, "suite",
                Instant.EPOCH, 100, state, 15, passed, failed, blocked, 15 - passed - failed - blocked, cleanup, 7, 0L);
    }

    private static ProjectFeedback plan(Interviews turns, Requirements requirements, Changes changes,
                                        AcceptanceSummary checks, Coverage coverage, Incidents drills) {
        var current = new Verification(checks == null ? State.STALE : State.CURRENT, "acc", checks, coverage, drills);
        var review = new ProjectReview(PROJECT, turns, ExecutionSummary.from(List.of()), requirements, changes,
                new ProjectReview.History(1, drills.runCount(), 0, 0), current, List.of(), null);
        var score = engine.evaluate(review);
        var result = ReviewPlan.prepare(score, Mode.DEMO, null, null, null);
        assertThat(result.assessment()).isSameAs(score);
        assertThat(result.strengths()).hasSizeLessThanOrEqualTo(2).extracting(Strength::metric).doesNotHaveDuplicates();
        assertThat(result.nextSteps()).hasSizeLessThanOrEqualTo(3).extracting(NextStep::metric).doesNotHaveDuplicates();
        int priority = 1;
        for (var step : result.nextSteps()) {
            assertThat(step.priority()).isEqualTo(priority++);
            assertThat(step.source()).startsWith("/api/v1/projects/7/");
            assertThat(step.action()).isNotBlank();
            assertThat(step.verify()).isNotBlank();
        }
        return result;
    }

    @Test
    void fullyVerifiedWorkProducesAPracticeSuggestionWithoutInventingAChange() {
        var result = plan(ANALYZED, CONFIRMED, NONE, PASS, COVERED, COMPLETE);
        assertThat(result.assessment().score()).isEqualByComparingTo("100");
        assertThat(result.strengths()).extracting(Strength::metric)
                .containsExactly(Metric.REQUIREMENT_VERIFICATION, Metric.INCIDENT_RESULTS);
        assertThat(result.nextSteps()).hasSize(1);
        assertThat(result.nextSteps().getFirst().goal()).contains("回归");
        assertThat(result.nextSteps().getFirst().source()).endsWith("?asOfRunId=drill");
        assertThat(result.summary()).doesNotContain("失败", "失分", "变更");
    }

    private static DeliveryReview delivery() {
        var issue = new DeliveryReview.Issue("LAST_CREATE", "最后一天订座",
                new DeliveryReview.Evidence(1, "private-run"), null);
        var task = new DeliveryReview.Task(3, "私有标题", 7, 10, Stage.READY, 23L, "baseline", "new-run", 1,
                1, 0, 0, "private-run", DeliveryReceipt.Status.REWORK, null, null, List.of(issue));
        return DeliveryReview.summarize(7, List.of(task));
    }

    @Test
    void checklistQuestionsDistinguishStaleBlockedAndVerifiedWhilePreservingDeliveryProgress() {
        var practice = new RegressionNotebook.Practice(3, "LAST_CREATE", RegressionNotebook.State.PENDING, "练习", "复核");
        var stale = new Summary(1, 0, 0, 0, 1, 1, 1, 0, "先核实接入版本。");
        var advice = DeliveryAdvice.prepare(delivery(), practice, stale);
        assertThat(advice.action()).contains("满足交付条件", "回归清单");
        assertThat(advice.question()).contains("旧回执");
        var blocked = new Summary(1, 0, 0, 1, 0, 0, 0, 0, "核对复测前置条件。");
        assertThat(DeliveryAdvice.prepare(delivery(), practice, blocked).question()).contains("前置条件");
        var cleanup = new Summary(1, 0, 0, 0, 1, 1, 0, 1, "核对旧回执中的清理结果。");
        var paused = DeliveryAdvice.prepare(delivery(), practice, cleanup);
        assertThat(paused.question()).contains("清理");
        assertThat(paused.goal()).contains("清理");
        assertThat(paused.task().stage()).isEqualTo(Stage.READY);
        var verified = new Summary(1, 1, 0, 0, 0, 0, 1, 0, "保留回归用例。");
        assertThat(DeliveryAdvice.questions(Stage.READY, verified).getFirst()).contains("反复失败", "已经验证");
    }

    @Test
    void savedChecklistIsOptionalForOlderReportsAndItsCountsMustMatchTheIssues() {
        var practice = new RegressionNotebook.Practice(3, "LAST_CREATE", RegressionNotebook.State.PENDING, "练习", "复核");
        var json = JsonMapper.builder().build();
        var legacy = DeliveryAdvice.prepare(delivery(), practice, null);
        var saved = json.writeValueAsString(legacy);
        assertThat(saved).doesNotContain("regression");
        assertThat(json.readValue(saved, DeliveryAdvice.class).consistent(7)).isTrue();
        var invalid = new Summary(2, 0, 0, 0, 2, 0, 0, 0, "错误的题数。");
        assertThat(DeliveryAdvice.prepare(delivery(), practice, invalid).consistent(7)).isFalse();
    }

    @Test
    void reviewerSeesOnlyAnonymousCountsAndCanChooseButCannotInventChecklistResults() {
        var score = plan(ANALYZED, CONFIRMED, NONE, PASS, COVERED, COMPLETE).assessment();
        var summary = new Summary(1, 0, 1, 0, 0, 0, 1, 0, "私有清单建议。");
        var practice = new RegressionNotebook.Practice(3, "LAST_CREATE", RegressionNotebook.State.REGRESSED,
                "私有操作", "私有验证");
        var plan = ReviewPlan.prepare(score, Mode.LIVE, delivery(), practice, summary);
        assertThat(plan.assessment()).isSameAs(score);
        assertThat(ReviewerExchange.input(plan)).contains("回归清单共 1 项", "历史反复失败 1 项")
                .doesNotContain("private-run", "私有", "LAST_CREATE", "taskId", "runId", "regression", "practice");
        String second = DeliveryAdvice.questions(Stage.READY, summary).getLast();
        String response = """
                {"summary":"记录重要边界用例。",
                 "strengths":[{"metric":"REQUIREMENT_VERIFICATION","comment":"有本版需求的通过证据。"},
                              {"metric":"INCIDENT_RESULTS","comment":"演练结果可用于对比。"}],
                 "nextSteps":[{"metric":"INCIDENT_RESULTS","action":"记录当前验收与演练依据。",
                               "verify":"对照前后两次演练报告。"}],
                 "deliveryQuestion":"%s"}
                """.formatted(second);
        var result = ReviewerExchange.read(response, plan, "deepseek");
        assertThat(result.delivery().regression()).isEqualTo(summary);
        assertThat(result.delivery().question()).isEqualTo(second);
        assertThat(result.delivery().consistent(7)).isTrue();
        assertThatThrownBy(() -> ReviewerExchange.read(response.replace("记录重要边界用例。", "回归清单已全部通过。"),
                plan, "deepseek")).isInstanceOf(ApiException.class);
    }

    @Test
    void aDefiniteFailureIsActionableEvenWhenAllEvidenceIsSettled() {
        var failure = new Incidents(IncidentReview.Status.FAILED, "acc", 1, "last", 4, 3, 2, 1, 0, 0, 3, 0);
        var result = plan(ANALYZED, CONFIRMED, NONE, PASS, COVERED, failure);
        assertThat(result.assessment().score()).isEqualByComparingTo("90.20");
        assertThat(result.nextSteps().getFirst().goal()).contains("失败");
        assertThat(result.nextSteps().getFirst().source()).endsWith("?asOfRunId=last");
        assertThat(result.strengths()).extracting(Strength::metric).doesNotContain(Metric.INCIDENT_RESULTS);
    }

    @Test
    void failedChecksAndMissingEvidenceTakePriorityOverUnreviewedDrafts() {
        var checks = acceptance(Status.FAILED, 10, 2, 2, CleanupStatus.VERIFIED);
        var mixed = new Coverage(1, 1, BigDecimal.valueOf(100), 0, 1, 0, 0, 0, null);
        var unused = new Incidents(IncidentReview.Status.NOT_RUN, "acc", 1, null, 0, 3, 0, 0, 0, 3, 0, 0);
        var result = plan(new Interviews(1, 2, 1, 1), new Requirements(2, 1, 1, 0, 0),
                new Changes(1, 1, 0, 0), checks, mixed, unused);
        assertThat(result.assessment().status()).isEqualTo(ProjectScore.Status.PARTIAL);
        assertThat(result.strengths()).isEmpty();
        assertThat(result.nextSteps()).extracting(NextStep::metric).containsExactly(
                Metric.ACCEPTANCE_CHECKS, Metric.REQUIREMENT_VERIFICATION, Metric.SOURCE_TRACE);
        assertThat(result.nextSteps().getFirst().source()).endsWith("/acceptance/runs/acc");
        assertThat(result.nextSteps().getLast().action()).contains("原始会话");
    }

    @Test
    void blockedAndStaleEvidenceNeverBecomesAPassedOrFailedExercise() {
        var checks = acceptance(Status.BLOCKED, 10, 0, 2, CleanupStatus.VERIFIED);
        var missing = new Coverage(1, 1, BigDecimal.valueOf(100), 0, 0, 1, 0, 0, null);
        var drills = new Incidents(IncidentReview.Status.BLOCKED, "acc", 1, "last", 1, 3, 0, 0, 1, 2, 0, 0);
        var blocked = plan(ANALYZED, CONFIRMED, NONE, checks, missing, drills);
        assertThat(blocked.nextSteps()).extracting(NextStep::goal).containsExactly(
                "查清验收受阻的原因", "排查需求验证阻塞", "核对演练前置条件");
        assertThat(blocked.assessment().points().lost()).isEqualByComparingTo("0");
        var none = new Incidents(IncidentReview.Status.NOT_RUN, null, 1, null, 0, 3, 0, 0, 0, 3, 0, 0);
        var stale = plan(ANALYZED, CONFIRMED, NONE, null,
                new Coverage(1, 1, BigDecimal.valueOf(100), 0, 0, 0, 1, 0, null), none);
        assertThat(stale.nextSteps()).extracting(NextStep::goal).containsExactly("更新失效的验收依据");
        assertThat(stale.nextSteps().getFirst().source()).endsWith("/acceptance/runs/acc");
    }

    @Test
    void eitherCleanupWarningWithholdsTheCompleteNarrative() {
        var warning = acceptance(Status.BLOCKED, 15, 0, 0, CleanupStatus.REVIEW_REQUIRED);
        var drills = new Incidents(IncidentReview.Status.REVIEW_REQUIRED, "acc", 1, "last", 4, 3, 3, 0, 0, 0, 3, 1);
        for (var result : List.of(plan(ANALYZED, CONFIRMED, NONE, warning, COVERED, COMPLETE),
                plan(ANALYZED, CONFIRMED, NONE, PASS, COVERED, drills))) {
            assertThat(result.status()).isEqualTo(ProjectFeedback.Status.SKIPPED);
            assertThat(result.summary()).contains("清理");
            assertThat(result.provider()).isNull();
            assertThat(result.strengths()).isEmpty();
            assertThat(result.nextSteps()).isEmpty();
        }
    }

    @Test
    void approvalMayNotInheritRequirementCoverageAndNoDecisionIsRewardedTwice() {
        var waiting = new Coverage(1, 1, BigDecimal.valueOf(100), 0, 0, 0, 1, 0, null);
        var result = plan(ANALYZED, CONFIRMED, new Changes(3, 1, 1, 1), PASS, waiting, COMPLETE);
        assertThat(result.strengths()).extracting(Strength::metric)
                .doesNotContain(Metric.CHANGE_RESOLUTION, Metric.REQUIREMENT_VERIFICATION);
        assertThat(result.nextSteps()).extracting(NextStep::metric)
                .containsExactly(Metric.CHANGE_RESOLUTION, Metric.REQUIREMENT_VERIFICATION);
        var outbound = ReviewerExchange.input(result);
        assertThat(outbound).contains("复测当前需求版本", "REQUIREMENT_VERIFICATION")
                .doesNotContain("private-version", "未公开的项目名称", "/api/", "asOfRunId", "acc", "drill",
                        "summary", "comment", "action", "verify", "applicationVersion", "projectId");
    }
}
