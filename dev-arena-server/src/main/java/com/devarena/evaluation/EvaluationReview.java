package com.devarena.evaluation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.devarena.acceptance.AcceptanceReport;
import com.devarena.acceptance.AcceptanceSummary;
import com.devarena.acceptance.BookingWindowRules;
import com.devarena.agent.reviewer.ProjectFeedback;
import com.devarena.clienttask.ClientTask.Stage;
import com.devarena.clienttask.DeliveryReceipt;
import com.devarena.clienttask.DeliveryReview;
import com.devarena.clienttask.RegressionNotebook;
import com.devarena.execution.model.ExecutionSummary;
import com.devarena.incident.IncidentReview;
import com.devarena.project.entity.Project;
import com.devarena.project.vo.ProjectResponse;
import com.devarena.review.ProjectReview;
import com.devarena.scoring.ProjectScore;
import com.devarena.scoring.ScoringRules.Metric;

/** 固定复盘，不查询数据库。交付前后使用相同的计分依据，只改变甲方专项证据。 */
final class EvaluationReview {

    private EvaluationReview() {
    }

    static boolean isDelivery(String id) {
        return "review-delivery-rework".equals(id) || "review-delivery-fixed".equals(id);
    }

    static ProjectReview fixture(String id) {
        boolean delivery = isDelivery(id);
        boolean fixed = "review-delivery-fixed".equals(id);
        String run = fixed ? "resubmitted" : "fixture";
        var project = new ProjectResponse(101L, "自习室练习", "study-room", 2,
                Project.Status.ACTIVE, Instant.EPOCH, Instant.EPOCH);
        var acceptance = new AcceptanceSummary(run, 101L, 2, "example", "study-room", 2, "suite", Instant.EPOCH,
                250, AcceptanceReport.Status.PASSED, 15, 15, 0, 0, 0, AcceptanceReport.CleanupStatus.VERIFIED,
                delivery ? 10 : 7, delivery ? 23L : 0L);
        var coverage = new ProjectReview.Coverage(1, 1, BigDecimal.valueOf(100), delivery ? 1 : 0, 0, 0,
                delivery ? 0 : 1, 0, null);
        var drills = new ProjectReview.Incidents(IncidentReview.Status.PASSED, run, 1, "drill", 3, 3, 3, 0, 0, 0, 3, 0);
        return new ProjectReview(project, new ProjectReview.Interviews(1, 1, 1, 0), ExecutionSummary.from(List.of()),
                new ProjectReview.Requirements(1, 0, 1, 0, 1), new ProjectReview.Changes(1, 0, 1, 0),
                new ProjectReview.History(fixed ? 3 : delivery ? 2 : 1, 3, 0, 0),
                new ProjectReview.Verification(ProjectReview.State.CURRENT, run, acceptance, coverage, drills),
                List.of(), delivery ? performance(fixed, run) : null);
    }

    private static DeliveryReview performance(boolean fixed, String run) {
        var issue = new DeliveryReview.Issue("LAST_CREATE", "最后一天订座",
                new DeliveryReview.Evidence(1, "fixture"), fixed ? new DeliveryReview.Evidence(2, run) : null);
        var task = new DeliveryReview.Task(3, "寒假提前订座", 7, 10, fixed ? Stage.DELIVERED : Stage.REWORK,
                23L, "baseline", fixed ? run : null, fixed ? 2 : 1, 1, 0, 0, run,
                fixed ? DeliveryReceipt.Status.PASSED : DeliveryReceipt.Status.REWORK, null, null, List.of(issue));
        return DeliveryReview.summarize(101, List.of(task));
    }

    static RegressionNotebook notebook(ProjectReview review) {
        return review.delivery() == null ? null : RegressionNotebook.from(review.delivery(),
                new BookingWindowRules.Rule(10, 23, 1L, 2), 2, "example", null, (task, check) -> null);
    }

    static boolean valid(String id, ProjectFeedback feedback) {
        if (isDelivery(id)) {
            boolean fixed = "review-delivery-fixed".equals(id);
            var review = fixture(id);
            var notebook = notebook(review);
            return feedback != null && feedback.status() == ProjectFeedback.Status.GENERATED
                    && feedback.assessment().status() == ProjectScore.Status.SCORED
                    && feedback.assessment().score().compareTo(BigDecimal.valueOf(100)) == 0
                    && feedback.delivery() != null && feedback.delivery().taskId() == 3
                    && feedback.delivery().performance().equals(review.delivery())
                    && notebook.recommendation().equals(feedback.delivery().practice())
                    && notebook.summary().equals(feedback.delivery().regression())
                    && feedback.delivery().goal().contains(fixed ? "回归测试" : "返工项");
        }
        return feedback != null && feedback.status() == ProjectFeedback.Status.GENERATED
                && feedback.assessment().status() == ProjectScore.Status.PARTIAL && feedback.assessment().score() == null
                && feedback.strengths().stream().noneMatch(s -> s.metric() == Metric.REQUIREMENT_VERIFICATION)
                && feedback.nextSteps().size() == 1
                && feedback.nextSteps().getFirst().metric() == Metric.REQUIREMENT_VERIFICATION
                && feedback.nextSteps().getFirst().source().equals("/api/v1/projects/101/acceptance/coverage");
    }
}
