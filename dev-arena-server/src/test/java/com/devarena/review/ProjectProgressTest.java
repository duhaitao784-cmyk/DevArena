package com.devarena.review;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.devarena.acceptance.AcceptanceReport;
import com.devarena.acceptance.AcceptanceSummary;
import com.devarena.agent.reviewer.ProjectFeedback;
import com.devarena.common.exception.ApiException;
import com.devarena.incident.IncidentReview;
import com.devarena.project.entity.Project;
import com.devarena.project.vo.ProjectResponse;
import com.devarena.review.ProjectReportComparison.Basis;
import com.devarena.review.ProjectReportComparison.Change;
import com.devarena.review.ProjectReview.Changes;
import com.devarena.scoring.ProjectScore;
import com.devarena.scoring.ProjectScore.Dimension;
import com.devarena.scoring.ProjectScoreEngine;
import com.devarena.scoring.ScoringRules.Metric;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProjectProgressTest {

    private static final Changes NONE = new Changes(0, 0, 0, 0);
    private static ProjectScoreEngine engine;

    @BeforeAll
    static void init() throws IOException {
        engine = new ProjectScoreEngine();
    }

    private static ProjectScore score(int passed, int failed, int pending) {
        return score(passed, failed, pending, NONE, 2, "suite", 1);
    }

    private static ProjectScore score(int passed, int failed, int pending, Changes changes, int revision,
                                      String suite, int catalog) {
        return score(passed, failed, pending, changes, revision, suite, catalog, 7, 0L);
    }

    private static ProjectScore score(int passed, int failed, int pending, Changes changes, int revision,
                                      String suite, int catalog, int days, long changeId) {
        var project = new ProjectResponse(7, "练习", "study-room", revision,
                Project.Status.ACTIVE, Instant.EPOCH, Instant.EPOCH);
        var run = new AcceptanceSummary("acc", 7, 2, "app", "study-room", revision, suite, Instant.EPOCH, 50,
                AcceptanceReport.Status.PASSED, 15, 15, 0, 0, 0, AcceptanceReport.CleanupStatus.VERIFIED, days, changeId);
        var coverage = new ProjectReview.Coverage(1, 1, BigDecimal.valueOf(100), 1, 0, 0, 0, 0, null);
        var status = failed > 0 ? IncidentReview.Status.FAILED
                : pending > 0 ? IncidentReview.Status.PARTIAL : IncidentReview.Status.PASSED;
        var drills = new ProjectReview.Incidents(status, "acc", catalog, "drill", passed + failed,
                passed + failed + pending, passed, failed, 0, pending, passed + failed, 0);
        var review = new ProjectReview(project, new ProjectReview.Interviews(1, 1, 1, 0), null,
                new ProjectReview.Requirements(1, 0, 1, 0, 1), changes, new ProjectReview.History(1, drills.runCount(), 0, 0),
                new ProjectReview.Verification(ProjectReview.State.CURRENT, "acc", run, coverage, drills), List.of(), null);
        return engine.evaluate(review);
    }

    private static ProjectReport report(String id, ProjectScore score, ProjectFeedback.NextStep... steps) {
        var feedback = new ProjectFeedback("project-reviewer", ProjectFeedback.Mode.DEMO, "demo",
                ProjectFeedback.Status.GENERATED, score, "原文", List.of(), List.of(steps), null);
        return new ProjectReport(id, 7, Instant.EPOCH, 1, feedback);
    }

    private static ProjectReportComparison compare(ProjectScore before, ProjectScore after) {
        return ProjectProgress.compare(report("first", before), report("last", after));
    }

    private static ProjectScore dimensions(ProjectScore original, List<Dimension> dimensions) {
        return new ProjectScore(original.projectId(), original.scenarioId(), original.scenarioRevision(),
                original.rulesVersion(), original.status(), original.score(), original.range(), original.points(),
                original.verification(), dimensions, original.findings());
    }

    private static Change drill(ProjectReportComparison result) {
        return result.dimensions().getLast().items().getFirst().change();
    }

    @Test
    void matchesStableIdsInsteadOfDimensionOrderMetricOrderOrLabels() {
        var old = score(3, 0, 0);
        var areas = new ArrayList<>(old.dimensions().reversed());
        var area = areas.removeLast();
        areas.add(new Dimension(area.id(), "原维度标题", area.points(), area.items().reversed()));
        var result = compare(dimensions(old, areas), old);
        assertThat(result.scoreDelta()).isEqualByComparingTo("0");
        assertThat(result.basis()).isEqualTo(Basis.FINAL_SCORES);
        assertThat(result.dimensions().getFirst().title()).isEqualTo("需求分析");
        assertThat(result.dimensions()).allSatisfy(d -> {
            assertThat(d.delta().earned()).isEqualByComparingTo("0");
            assertThat(d.items()).allSatisfy(item -> assertThat(item.change()).isEqualTo(Change.UNCHANGED));
        });
    }

    @Test
    void newlyConfirmedFailuresAndPendingWorkAreSeparateFromRegressionAndRecovery() {
        var waiting = score(2, 0, 1);
        var failed = score(2, 1, 0);
        assertThat(drill(compare(waiting, failed))).isEqualTo(Change.NEW_LOSS);
        assertThat(drill(compare(failed, waiting))).isEqualTo(Change.MORE_PENDING);
        assertThat(compare(failed, waiting).progress().improved()).isEmpty();
        assertThat(drill(compare(score(0, 0, 3), score(1, 1, 1)))).isEqualTo(Change.MIXED);
        var fewer = compare(score(2, 1, 0), score(2, 0, 0));
        assertThat(fewer.scoreDelta()).isPositive();
        assertThat(fewer.progress().improved()).isEmpty();
        assertThat(drill(fewer)).isEqualTo(Change.EVIDENCE_CHANGED);
    }

    @Test
    void allThreeDrillOutcomesProduceConsistentDeltasIncludingRoundingAndPendingEvidence() {
        var snapshots = new ArrayList<ProjectScore>();
        for (int passed = 0; passed <= 3; passed++) {
            for (int failed = 0; failed <= 3 - passed; failed++) {
                snapshots.add(score(passed, failed, 3 - passed - failed));
            }
        }
        for (var before : snapshots) {
            for (var after : snapshots) {
                var result = compare(before, after);
                var delta = result.delta();
                assertThat(delta.earned().add(delta.lost()).add(delta.pending())).isEqualByComparingTo("0");
                assertThat(delta.earned()).isEqualByComparingTo(result.dimensions().getLast().delta().earned());
                assertThat(result.scoreDelta() != null).isEqualTo(before.score() != null && after.score() != null);
                assertThat(result.minimumDelta() != null).isEqualTo(before.range() != null && after.range() != null);
                if (result.scoreDelta() != null) {
                    assertThat(result.scoreDelta()).isEqualByComparingTo(after.score().subtract(before.score()));
                }
                if (drill(result) == Change.IMPROVED) {
                    assertThat(delta.earned()).isPositive();
                    assertThat(delta.lost()).isNotPositive();
                }
                if (drill(result) == Change.REGRESSED) {
                    assertThat(delta.earned()).isNegative();
                    assertThat(delta.lost()).isPositive();
                }
            }
        }
    }

    @Test
    void whenTheScopeChangesEvenTwoFinalGradesDoNotHaveAComparableDelta() {
        var before = score(2, 1, 0);
        var after = score(2, 1, 0, new Changes(1, 0, 0, 1), 2, "suite", 1);
        var result = compare(before, after);
        assertThat(result.from().score()).isEqualByComparingTo("90.20");
        assertThat(result.to().score()).isEqualByComparingTo("91.67");
        assertThat(result.basis()).isEqualTo(Basis.SCOPE_CHANGED);
        assertThat(result.scoreDelta()).isNull();
        assertThat(result.delta().applicable()).isEqualTo(15);
        assertThat(result.progress().improved()).isEmpty();
    }

    @Test
    void roundingPendingPointsToZeroDoesNotTurnAPartialScoreIntoAFinalGrade() {
        var onePending = score(3, 0, 0, new Changes(10000, 1, 9999, 0), 2, "suite", 1);
        var result = compare(onePending, onePending);
        assertThat(result.to().points().pending()).isEqualByComparingTo("0");
        assertThat(result.progress().pending()).containsExactly(Metric.CHANGE_RESOLUTION);
        assertThat(result.basis()).isEqualTo(Basis.PARTIAL_RANGES);
        assertThat(result.scoreDelta()).isNull();
    }

    @Test
    void rejectsAChangedScenarioSuiteCatalogOrWeightInsteadOfInferringImprovement() {
        var old = score(1, 1, 1);
        var dimensions = new ArrayList<>(old.dimensions());
        var area = dimensions.removeLast();
        var item = area.items().getFirst();
        var weight = new ProjectScore.Points(30, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, 0);
        var changed = new ProjectScore.Item(item.id(), item.title(), item.state(), weight, item.counts(),
                item.detail(), item.source());
        dimensions.add(new Dimension(area.id(), area.title(), weight, List.of(changed)));
        for (var next : List.of(score(3, 0, 0, NONE, 3, "suite", 1), score(3, 0, 0, NONE, 2, "new-suite", 1),
                score(3, 0, 0, NONE, 2, "suite", 2), score(3, 0, 0, NONE, 2, "suite", 1, 10, 8L),
                score(3, 0, 0, NONE, 2, "suite", 1, 7, 9L), dimensions(old, dimensions))) {
            assertThatThrownBy(() -> compare(old, next)).isInstanceOfSatisfying(ApiException.class, failure -> {
                assertThat(failure.status()).isEqualTo(HttpStatus.CONFLICT);
                assertThat(failure.error().code()).isEqualTo("PROJECT_REPORTS_INCOMPATIBLE");
            });
        }
    }

    @Test
    void missingOrDuplicatedMetricsCannotSilentlyReplaceOneAnother() {
        var old = score(1, 1, 1);
        var area = old.dimensions().getFirst();
        var first = area.items().getFirst();
        for (var items : List.of(List.of(first), List.of(first, first, area.items().getLast()))) {
            var dimensions = new ArrayList<>(old.dimensions());
            dimensions.set(0, new Dimension(area.id(), area.title(), area.points(), items));
            assertThatThrownBy(() -> compare(old, dimensions(old, dimensions)))
                    .isInstanceOfSatisfying(ApiException.class, failure ->
                            assertThat(failure.error().code()).isEqualTo("PROJECT_REPORT_INVALID"));
        }
    }

    @Test
    void damagedPointBreakdownsDoNotProduceMisleadingChanges() {
        var original = score(2, 1, 0);
        for (var invalid : List.of(new ProjectScore.Points(25, null, BigDecimal.ZERO, BigDecimal.ZERO, 0),
                new ProjectScore.Points(25, BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO, 0))) {
            var areas = new ArrayList<>(original.dimensions());
            var first = areas.getFirst();
            areas.set(0, new Dimension(first.id(), first.title(), invalid, first.items()));
            assertThatThrownBy(() -> compare(original, dimensions(original, areas)))
                    .isInstanceOfSatisfying(ApiException.class, failure ->
                            assertThat(failure.error().code()).isEqualTo("PROJECT_REPORT_INVALID"));
        }
    }

    @Test
    void exportsOnlyTheLaterAdviceAsPlainTextAndRendersTheSameReportDeterministically() {
        var old = score(1, 1, 1);
        var step = new ProjectFeedback.NextStep(1, Metric.INCIDENT_RESULTS, "", "", "复测 | 演练",
                "查看回执\n# 插入标题\n![外部图片](https://invalid.test/pic)", "核对 <html>。");
        var result = ProjectProgress.compare(report("first", old), report("second", old, step));
        assertThat(ProjectComparisonDocument.render(result)).isEqualTo(ProjectComparisonDocument.render(result))
                .contains("复测 \\| 演练", "\\# 插入标题", "\\!\\[外部图片\\]", "\\<html\\>", "不适用")
                .doesNotContain("\n# 插入标题", "![外部图片]", "<html>", "null");
    }
}
