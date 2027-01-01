package com.devarena.scoring;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.devarena.acceptance.AcceptanceReport;
import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceSummary;
import com.devarena.incident.IncidentReview;
import com.devarena.project.entity.Project;
import com.devarena.project.vo.ProjectResponse;
import com.devarena.review.ProjectReview;
import com.devarena.review.ProjectReview.Changes;
import com.devarena.review.ProjectReview.Coverage;
import com.devarena.review.ProjectReview.Incidents;
import com.devarena.review.ProjectReview.Interviews;
import com.devarena.review.ProjectReview.Requirements;
import com.devarena.review.ProjectReview.Verification;
import com.devarena.scoring.ProjectScore.Counts;
import com.devarena.scoring.ProjectScore.Points;
import com.devarena.scoring.ProjectScore.State;
import com.devarena.scoring.ProjectScore.Status;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProjectScoreEngineTest {

    private static final ProjectResponse PROJECT = new ProjectResponse(7, "练习", "study-room", 2,
            Project.Status.ACTIVE, Instant.EPOCH, Instant.EPOCH);
    private static final Changes NONE = new Changes(0, 0, 0, 0);
    private static final Requirements CONFIRMED = new Requirements(1, 0, 1, 0, 1);
    private static final Coverage PASS = new Coverage(1, 1, BigDecimal.valueOf(100), 1, 0, 0, 0, 0, null);
    private static final AcceptanceSummary ACCEPTED = new AcceptanceSummary("acc", 7, 2, "app", "study-room",
            2, "suite", Instant.EPOCH, 250, AcceptanceReport.Status.PASSED, 15, 15, 0, 0, 0, CleanupStatus.VERIFIED, 7, 0L);
    private static ProjectScoreEngine engine;

    @BeforeAll
    static void createEngine() throws IOException {
        engine = new ProjectScoreEngine();
    }

    private static Incidents incidents(int passed, int failed, int blocked, int notRun) {
        var status = failed > 0 ? IncidentReview.Status.FAILED : blocked > 0 ? IncidentReview.Status.BLOCKED
                : notRun > 0 ? IncidentReview.Status.PARTIAL : IncidentReview.Status.PASSED;
        return new Incidents(status, "acc", 1, "drill", passed + failed + blocked,
                passed + failed + blocked + notRun, passed, failed, blocked, notRun, passed + failed, 0);
    }

    private static ProjectScore evaluate(Changes changes, Incidents drills) {
        return evaluate(new Interviews(1, 1, 1, 0), CONFIRMED, changes, ACCEPTED, PASS, drills);
    }

    private static ProjectScore evaluate(Interviews turns, Requirements requirements, Changes changes,
                                         AcceptanceSummary acceptance, Coverage coverage, Incidents drills) {
        var review = new ProjectReview(PROJECT, turns, null, requirements, changes,
                new ProjectReview.History(1, drills.runCount(), 0, 0),
                new Verification(ProjectReview.State.CURRENT, "acc", acceptance, coverage, drills), List.of(), null);
        var result = engine.evaluate(review);
        assertThat(engine.evaluate(review)).isEqualTo(result);
        assertThat(result.rulesVersion()).isEqualTo(engine.rules().version());
        check(result.points());
        for (var dimension : result.dimensions()) {
            check(dimension.points());
            for (var item : dimension.items()) {
                check(item.points());
                assertThat(item.source()).startsWith("/api/v1/projects/7/");
            }
        }
        return result;
    }

    private static void check(Points value) {
        assertThat(value.earned().add(value.lost()).add(value.pending()))
                .isEqualByComparingTo(BigDecimal.valueOf(value.applicable()));
        assertThat(value.earned()).isNotNegative();
        assertThat(value.lost()).isNotNegative();
        assertThat(value.pending()).isNotNegative();
    }

    @Test
    void noChangeDoesNotAwardFifteenFreePointsAndKnownFailuresCanReceiveACompleteScore() {
        var result = evaluate(NONE, incidents(2, 1, 0, 0));
        assertThat(result.status()).isEqualTo(Status.SCORED);
        assertThat(result.range()).isNull();
        assertThat(result.points().applicable()).isEqualTo(85);
        assertThat(result.points().earned()).isEqualByComparingTo("76.67");
        assertThat(result.points().lost()).isEqualByComparingTo("8.33");
        assertThat(result.score()).isEqualByComparingTo("90.20");
        assertThat(result.dimensions().get(1).items().getFirst().state()).isEqualTo(State.NOT_APPLICABLE);
        assertThat(evaluate(NONE, incidents(3, 0, 0, 0)).score()).isEqualByComparingTo("100.00");
    }

    @Test
    void decisionsOfEitherKindCountOnceAndPendingWorkKeepsItsOwnShare() {
        var drills = incidents(3, 0, 0, 0);
        var decided = evaluate(new Changes(2, 0, 1, 1), drills);
        assertThat(decided.score()).isEqualByComparingTo("100");
        var pending = evaluate(new Changes(4, 1, 1, 2), drills);
        assertThat(pending.status()).isEqualTo(Status.PARTIAL);
        assertThat(pending.score()).isNull();
        assertThat(pending.points().excluded()).isZero();
        assertThat(pending.points().pending()).isEqualByComparingTo("3.75");
        assertThat(pending.range().minimum()).isEqualByComparingTo("96.25");
        assertThat(pending.range().maximum()).isEqualByComparingTo("100");
    }

    @Test
    void failedAndBlockedAreDistinctAndRoundingDoesNotDropAPenny() {
        var result = evaluate(new Changes(1, 0, 1, 0), incidents(1, 1, 1, 0));
        assertThat(result.score()).isNull();
        assertThat(result.points().earned()).isEqualByComparingTo("83.33");
        assertThat(result.points().lost()).isEqualByComparingTo("8.34");
        assertThat(result.points().pending()).isEqualByComparingTo("8.33");
        assertThat(result.range().maximum()).isEqualByComparingTo("91.66");
        var item = result.dimensions().getLast().items().getFirst();
        assertThat(item.state()).isEqualTo(State.PARTIAL);
        assertThat(item.counts()).isEqualTo(new Counts(3, 1, 1, 1));
        assertThat(item.source()).endsWith("/incidents/review?asOfRunId=drill");
    }

    @Test
    void analyzedTurnsReviewedDraftsAndOriginalSourcesUseThreeDifferentDenominators() {
        var requirements = new Requirements(5, 1, 3, 1, 2);
        var coverage = new Coverage(3, 2, new BigDecimal("66.67"), 1, 1, 0, 0, 1, null);
        var summary = new AcceptanceSummary("acc", 7, 2, "app", "study-room", 2, "suite", Instant.EPOCH, 200,
                AcceptanceReport.Status.FAILED, 15, 10, 1, 2, 2, CleanupStatus.VERIFIED, 7, 0L);
        var result = evaluate(new Interviews(2, 4, 1, 3), requirements, NONE, summary, coverage, incidents(1, 0, 0, 2));
        var process = result.dimensions().getFirst();
        assertThat(process.items()).extracting(ProjectScore.Item::counts).containsExactly(
                new Counts(4, 1, 0, 3), new Counts(5, 4, 0, 1), new Counts(3, 2, 1, 0));
        assertThat(process.points().earned()).isEqualByComparingTo("15.92");
        assertThat(process.points().lost()).isEqualByComparingTo("3.33");
        assertThat(process.points().pending()).isEqualByComparingTo("5.75");
        var implementation = result.dimensions().get(2);
        assertThat(implementation.items()).extracting(ProjectScore.Item::counts)
                .containsExactly(new Counts(15, 10, 1, 4), new Counts(3, 1, 1, 1));
        assertThat(implementation.points().earned()).isEqualByComparingTo("18.33");
    }

    @Test
    void unavailableCatalogOrUnverifiedCleanupCannotProduceAHundredPointGrade() {
        var missing = new Incidents(IncidentReview.Status.NO_CATALOG, null, null, null, 0, 0, 0, 0, 0, 0, 0, 0);
        var unavailable = evaluate(NONE, missing);
        assertThat(unavailable.status()).isEqualTo(Status.UNSUPPORTED);
        assertThat(unavailable.score()).isNull();
        assertThat(unavailable.range()).isNull();
        var flagged = new Incidents(IncidentReview.Status.REVIEW_REQUIRED, "acc", 1, "drill", 4, 3,
                3, 0, 0, 0, 3, 1);
        var held = evaluate(NONE, flagged);
        assertThat(held.status()).isEqualTo(Status.REVIEW_REQUIRED);
        assertThat(held.score()).isNull();
        assertThat(held.range()).isNull();
        var blocked = new AcceptanceSummary("acc", 7, 2, "app", "study-room", 2, "suite", Instant.EPOCH, 200,
                AcceptanceReport.Status.BLOCKED, 15, 15, 0, 0, 0, CleanupStatus.REVIEW_REQUIRED, 7, 0L);
        assertThat(evaluate(new Interviews(1, 1, 1, 0), CONFIRMED, NONE, blocked,
                new Coverage(1, 1, BigDecimal.valueOf(100), 0, 0, 1, 0, 0, null), incidents(0, 0, 0, 3))
                .status()).isEqualTo(Status.REVIEW_REQUIRED);
    }

    @Test
    void zeroDenominatorsAndSmallOutstandingSharesDoNotTurnIntoAPass() {
        var result = evaluate(new Interviews(1, 1, 1, 0), new Requirements(2, 0, 0, 2, 0), NONE, ACCEPTED,
                new Coverage(0, 0, null, 0, 0, 0, 0, 0, null), incidents(3, 0, 0, 0));
        assertThat(result.points().pending()).isEqualByComparingTo("25");
        assertThat(result.score()).isNull();
        var tiny = evaluate(new Changes(100_000, 1, 99_999, 0), incidents(3, 0, 0, 0));
        assertThat(tiny.status()).isEqualTo(Status.PARTIAL);
        assertThat(tiny.score()).isNull();
    }

    @Test
    void checksEveryDistributionOfSmallCountsAndRejectsImpossibleOrOverflowingCounts() {
        for (long total = 0; total <= 25; total++) {
            for (long met = 0; met <= total; met++) {
                for (long missed = 0; missed <= total - met; missed++) {
                    check(Points.allocate(25, new Counts(total, met, missed, total - met - missed)));
                }
            }
        }
        check(Points.allocate(100, new Counts(Long.MAX_VALUE, Long.MAX_VALUE - 3, 2, 1)));
        assertThatThrownBy(() -> new Counts(1, -1, 1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Counts(0, Long.MAX_VALUE, Long.MAX_VALUE, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Counts(3, 1, 0, 1)).isInstanceOf(IllegalArgumentException.class);
    }
}
