package com.devarena.review;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.devarena.agent.reviewer.DeliveryAdvice;
import com.devarena.agent.reviewer.ProjectFeedback.Mode;
import com.devarena.agent.reviewer.ProjectFeedback.NextStep;
import com.devarena.scoring.ProjectScore.Counts;
import com.devarena.scoring.ProjectScore.Item;
import com.devarena.scoring.ProjectScore.Points;
import com.devarena.scoring.ProjectScore.Range;
import com.devarena.scoring.ProjectScore.State;
import com.devarena.scoring.ProjectScore.Status;
import com.devarena.scoring.ScoringRules.Area;
import com.devarena.scoring.ScoringRules.Metric;

/** 所有差值均为后一份减前一份。仅在评分范围相同且两次均正式出分时提供 scoreDelta。 */
public record ProjectReportComparison(long projectId, String scenarioId, int scenarioRevision, String rulesVersion,
                                      Snapshot from, Snapshot to, Basis basis, BigDecimal scoreDelta,
                                      BigDecimal minimumDelta, BigDecimal maximumDelta, Delta delta,
                                      String summary, List<String> notes, Progress progress,
                                      List<Dimension> dimensions, List<NextStep> nextSteps) {

    public enum Basis { FINAL_SCORES, PARTIAL_RANGES, NOW_SCORED, NOW_PARTIAL, SCOPE_CHANGED }

    public enum Change {
        IMPROVED, REGRESSED, NEW_LOSS, MORE_PENDING, MIXED, SCOPE_CHANGED, EVIDENCE_CHANGED, UNCHANGED
    }

    public record Snapshot(String reportId, Instant createdAt, String source, Mode mode, String provider,
                           Status status, BigDecimal score, Range range, Points points,
                           ProjectReview.Verification verification, DeliveryAdvice delivery) {
        static Snapshot of(ProjectReport report) {
            var feedback = report.feedback();
            var score = feedback.assessment();
            return new Snapshot(report.reportId(), report.createdAt(), ProjectReport.path(report.projectId(), report.reportId()),
                    feedback.mode(), feedback.provider(), score.status(), score.score(), score.range(),
                    score.points(), score.verification(), feedback.delivery());
        }
    }

    public record Delta(BigDecimal earned, BigDecimal lost, BigDecimal pending, int applicable) {
        static Delta between(Points before, Points after) {
            return new Delta(after.earned().subtract(before.earned()), after.lost().subtract(before.lost()),
                    after.pending().subtract(before.pending()), after.applicable() - before.applicable());
        }
    }

    /** improved 和 regressed 展示变化，failed 和 pending 展示后一份仍需关注的指标，两组可以重叠。 */
    public record Progress(List<Metric> improved, List<Metric> regressed, List<Metric> failed, List<Metric> pending) {
    }

    public record Dimension(Area id, String title, Points before, Points after, Delta delta, List<MetricChange> items) {
    }

    public record MetricChange(Metric id, String title, Change change, Evidence before, Evidence after, Delta delta) {
    }

    public record Evidence(State state, Points points, Counts counts, String detail, String source) {
        static Evidence of(Item item) {
            return new Evidence(item.state(), item.points(), item.counts(), item.detail(), item.source());
        }
    }
}
