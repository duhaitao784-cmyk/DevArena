package com.devarena.evaluation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.devarena.acceptance.AcceptanceReport;
import com.devarena.acceptance.AcceptanceSummary;
import com.devarena.agent.reviewer.ProjectFeedback;
import com.devarena.execution.model.ExecutionSummary;
import com.devarena.incident.IncidentReview;
import com.devarena.project.entity.Project;
import com.devarena.project.vo.ProjectResponse;
import com.devarena.review.ProjectReview;
import com.devarena.scoring.ProjectScore;
import com.devarena.scoring.ScoringRules.Metric;

/** 固定练习。旧验收通过，变更后的需求已重新关联用例，但新版本尚未复测。 */
final class EvaluationReview {

    private EvaluationReview() {
    }

    static ProjectReview changedRequirement() {
        var project = new ProjectResponse(101L, "自习室练习", "study-room", 2,
                Project.Status.ACTIVE, Instant.EPOCH, Instant.EPOCH);
        var acceptance = new AcceptanceSummary("fixture", 101L, 2, "example", "study-room", 2, "suite", Instant.EPOCH,
                250, AcceptanceReport.Status.PASSED, 15, 15, 0, 0, 0, AcceptanceReport.CleanupStatus.VERIFIED, 7, 0L);
        var coverage = new ProjectReview.Coverage(1, 1, BigDecimal.valueOf(100), 0, 0, 0, 1, 0, null);
        var drills = new ProjectReview.Incidents(IncidentReview.Status.PASSED, "fixture", 1, "drill", 3, 3, 3, 0, 0, 0, 3, 0);
        return new ProjectReview(project, new ProjectReview.Interviews(1, 1, 1, 0), ExecutionSummary.from(List.of()),
                new ProjectReview.Requirements(1, 0, 1, 0, 1), new ProjectReview.Changes(1, 0, 1, 0),
                new ProjectReview.History(1, 3, 0, 0),
                new ProjectReview.Verification(ProjectReview.State.CURRENT, "fixture", acceptance, coverage, drills), List.of());
    }

    static boolean valid(ProjectFeedback feedback) {
        return feedback != null && feedback.status() == ProjectFeedback.Status.GENERATED
                && feedback.assessment().status() == ProjectScore.Status.PARTIAL && feedback.assessment().score() == null
                && feedback.strengths().stream().noneMatch(s -> s.metric() == Metric.REQUIREMENT_VERIFICATION)
                && feedback.nextSteps().size() == 1
                && feedback.nextSteps().getFirst().metric() == Metric.REQUIREMENT_VERIFICATION
                && feedback.nextSteps().getFirst().source().equals("/api/v1/projects/101/acceptance/coverage");
    }
}
