package com.devarena.review;

import java.math.BigDecimal;
import java.util.List;

import com.devarena.acceptance.AcceptanceSummary;
import com.devarena.acceptance.CoverageReport;
import com.devarena.acceptance.CoverageService;
import com.devarena.clienttask.DeliveryReview;
import com.devarena.execution.model.ExecutionSummary;
import com.devarena.incident.IncidentReview;
import com.devarena.project.vo.ProjectResponse;

/** 项目全程的统计和当前可采用的验证结果分开呈现。各项均可通过已有接口回查。 */
public record ProjectReview(ProjectResponse project, Interviews interviews, ExecutionSummary executions,
                            Requirements requirements, Changes changes, History history,
                            Verification verification, List<ReviewFinding> findings, DeliveryReview delivery) {

    public record Interviews(long conversations, long turns, long analyzed, long pending) {
    }

    public record Requirements(long total, long drafts, long confirmed, long rejected, long confirmedWithSource) {
    }

    public record Changes(long total, long pending, long approved, long rejected) {
    }

    public record History(long acceptanceRuns, long incidentRuns, long acceptanceCleanupReviews,
                          long incidentCleanupReviews) {
    }

    public enum State { SCENARIO_UNAVAILABLE, NO_SUITE, NOT_RUN, STALE, CURRENT }

    public record Verification(State state, String latestRunId, AcceptanceSummary acceptance,
                               Coverage coverage, Incidents incidents) {

        static Verification unavailable(State state) {
            return new Verification(state, null, null, null, null);
        }

        static Verification from(CoverageService.Evidence evidence, IncidentReview review) {
            var latest = evidence.latest();
            var reason = evidence.mismatch();
            // V7 报告没有需求快照，整轮的检查结果仍然有效。单条需求不能据此认定通过。
            var state = switch (reason) {
                case NO_RUN -> State.NOT_RUN;
                case NO_SNAPSHOT -> State.CURRENT;
                case null -> State.CURRENT;
                default -> State.STALE;
            };
            var coverage = evidence.coverage();
            var counts = new Coverage(coverage.total(), coverage.covered(),
                    coverage.total() == 0 ? null : coverage.coverageRate(), coverage.passed(), coverage.failed(),
                    coverage.blocked(), coverage.notRun(), coverage.uncovered(), reason);
            return new Verification(state, coverage.runId(), state == State.CURRENT ? latest : null, counts,
                    Incidents.from(review));
        }
    }

    public record Coverage(int total, int covered, BigDecimal coverageRate, int passed, int failed,
                           int blocked, int notRun, int uncovered, CoverageReport.Reason reason) {
    }

    public record Incidents(IncidentReview.Status status, String acceptanceRunId, Integer catalogRevision,
                            String asOfRunId, int runCount, int total, int passed, int failed, int blocked,
                            int notRun, int triggered, int cleanupReviewCount) {

        static Incidents from(IncidentReview review) {
            return new Incidents(review.status(), review.baseline() == null ? null : review.baseline().acceptanceRunId(),
                    review.catalogRevision(), review.asOfRunId(), review.runCount(), review.total(), review.passed(),
                    review.failed(), review.blocked(), review.notRun(), review.triggered(), review.cleanupReviewCount());
        }
    }
}
