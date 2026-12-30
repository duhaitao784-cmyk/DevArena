package com.devarena.acceptance;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.devarena.acceptance.AcceptanceComparison.Change;
import com.devarena.acceptance.AcceptanceReport.Check;
import com.devarena.acceptance.AcceptanceReport.Cleanup;
import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Pending;
import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.acceptance.AcceptanceReport.Status;
import com.devarena.common.exception.ApiException;
import com.devarena.integration.model.ApplicationManifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AcceptanceComparisonTest {

    private static final Slot SLOT = new Slot("2030-08-12", "09:00", "10:00");
    private static final Cleanup CLEAN = new Cleanup(CleanupStatus.VERIFIED, 2, "AVAILABLE", List.of());

    @Test
    void matchesByIdAndIgnoresDynamicReceiptTextDatesAndDurations() {
        var first = run(check("A", Status.PASSED), check("B", Status.FAILED));
        var next = run(check("B", Status.FAILED), new Check("A", "更新标题",
                new Slot("2030-08-13", "10:00", "11:00"), "expected", Status.PASSED, "OK", "新的预约", 888));
        var result = AcceptanceComparison.between(first, next);
        assertThat(result.differences()).isEmpty();
        assertThat(result.unchanged()).isEqualTo(2);
        assertThat(result.cleanupChanged()).isFalse();
        assertThat(result.durationDeltaMs()).isEqualTo(next.durationMs() - first.durationMs());
    }

    @ParameterizedTest
    @CsvSource({
            "FAILED,PASSED,FIXED", "PASSED,FAILED,REGRESSED", "PASSED,BLOCKED,NOW_BLOCKED",
            "FAILED,BLOCKED,NOW_BLOCKED", "PASSED,SKIPPED,NOW_SKIPPED", "FAILED,SKIPPED,NOW_SKIPPED",
            "SKIPPED,BLOCKED,NOW_BLOCKED", "BLOCKED,SKIPPED,NOW_SKIPPED", "SKIPPED,FAILED,RESUMED",
            "BLOCKED,FAILED,RESUMED", "SKIPPED,PASSED,RESUMED", "BLOCKED,PASSED,RESUMED"
    })
    void onlyDirectPassFailTransitionsCountAsFixesOrRegressions(Status before, Status after, Change expected) {
        var result = AcceptanceComparison.between(run(check("A", before)), run(check("A", after)));
        assertThat(result.differences()).singleElement().satisfies(item -> {
            assertThat(item.change()).isEqualTo(expected);
            assertThat(item.before().status()).isEqualTo(before);
            assertThat(item.after().status()).isEqualTo(after);
        });
        assertThat(result.fixed()).isEqualTo(expected == Change.FIXED ? 1 : 0);
        assertThat(result.regressed()).isEqualTo(expected == Change.REGRESSED ? 1 : 0);
        assertThat(result.unchanged()).isZero();
    }

    @Test
    void aChangedErrorCodeIsVisibleEvenIfTheStatusIsTheSame() {
        var result = AcceptanceComparison.between(run(check("A", Status.FAILED)),
                run(new Check("A", "A", SLOT, "expected", Status.FAILED, "OTHER_ERROR", "another failure", 5)));
        assertThat(result.differences().getFirst().change()).isEqualTo(Change.CODE_CHANGED);
        assertThat(result.fixed() + result.regressed()).isZero();
    }

    @Test
    void summarizesCleanupIndependentlyWithoutLeakingOrComparingTrialIdentifiers() {
        var success = check("A", Status.PASSED);
        var first = run(2, review("one"), List.of(success));
        var second = run(2, review("two"), List.of(success));
        var unchanged = AcceptanceComparison.between(first, second);
        assertThat(unchanged.cleanupChanged()).isFalse();
        assertThat(unchanged.fromCleanup().pendingCodes()).containsExactly("CANCELLATION_UNCONFIRMED");
        var improved = AcceptanceComparison.between(first, run(success));
        assertThat(improved.cleanupChanged()).isTrue();
        assertThat(improved.differences()).isEmpty();
        assertThat(improved.from().status()).isEqualTo(Status.BLOCKED);
        assertThat(improved.to().status()).isEqualTo(Status.PASSED);
        assertThat(improved.fixed()).isZero();
    }

    @Test
    void refusesDifferentScenarioRevisionsCaseSetsDuplicateIdsOrChangedExpectations() {
        var first = check("A", Status.PASSED);
        var second = check("B", Status.FAILED);
        var changed = new Check("A", "A", SLOT, "different", Status.PASSED, "OK", "OK", 0);
        var base = run(first, second);
        for (var other : List.of(run(3, CLEAN, List.of(first, second)), run(first), run(first, first),
                run(first, check("C", Status.PASSED)), run(changed, second))) {
            assertThatThrownBy(() -> AcceptanceComparison.between(base, other)).isInstanceOfSatisfying(ApiException.class,
                    ex -> assertThat(ex.error().code()).isEqualTo("ACCEPTANCE_RUNS_INCOMPATIBLE"));
        }
    }

    private static Cleanup review(String id) {
        return new Cleanup(CleanupStatus.REVIEW_REQUIRED, 1, "NOT_CHECKED",
                List.of(new Pending("guest-" + id, "test-" + id, id, SLOT, "CANCELLATION_UNCONFIRMED")));
    }

    private static Check check(String id, Status status) {
        return new Check(id, id, SLOT, "expected", status, status == Status.PASSED ? "OK" : status.name(), "actual", 5);
    }

    private static AcceptanceReport run(Check... checks) {
        return run(2, CLEAN, List.of(checks));
    }

    private static AcceptanceReport run(int revision, Cleanup cleanup, List<Check> checks) {
        var manifest = new ApplicationManifest(1, "study-room", revision, "0.2.0", ApplicationManifest.Status.UP, List.of());
        return AcceptanceReport.summarize(UUID.randomUUID().toString(), 1L, 2, manifest, Instant.now(), System.nanoTime(),
                "S001", SLOT, checks, cleanup, new BookingWindowRules.Rule(7, 0, null, null));
    }
}
