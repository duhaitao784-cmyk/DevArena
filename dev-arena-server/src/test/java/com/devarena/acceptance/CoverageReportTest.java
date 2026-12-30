package com.devarena.acceptance;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.devarena.acceptance.AcceptanceReport.Check;
import com.devarena.acceptance.AcceptanceReport.Cleanup;
import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.acceptance.AcceptanceReport.Status;
import com.devarena.acceptance.CoverageReport.Entry;
import com.devarena.acceptance.CoverageReport.Reason;
import com.devarena.integration.model.ApplicationManifest;
import com.devarena.requirement.entity.Requirement.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class CoverageReportTest {

    private static final Slot SLOT = new Slot("2030-06-02", "09:00", "10:00");

    @Test
    void judgesEachRequirementByItsOwnCasesAndCountsSharedCasesOnlyOncePerRequirement() {
        var rows = List.of(row(1, "A"), row(2, "A", "B", "C"), row(3, "C"), row(4, "D"),
                row(5, "MISSING"), row(6));
        var result = evaluate(rows, rows, CleanupStatus.VERIFIED);
        assertThat(result.runStatus()).isEqualTo(Status.FAILED);
        assertThat(result.total()).isEqualTo(6);
        assertThat(result.covered()).isEqualTo(5);
        assertThat(result.coverageRate()).isEqualByComparingTo("83.33");
        assertThat(result.passed()).isOne();
        assertThat(result.failed()).isOne();
        assertThat(result.blocked()).isEqualTo(3);
        assertThat(result.uncovered()).isOne();
        assertThat(result.notRun()).isZero();
        assertThat(result.requirements()).extracting(Entry::reason).containsExactly(
                Reason.ALL_PASSED, Reason.CASE_FAILED, Reason.CASE_BLOCKED, Reason.CASE_SKIPPED,
                Reason.CASE_MISSING, Reason.NO_CASES);
        assertThat(result.requirements().get(1).checks()).extracting(Check::id).containsExactly("A", "B", "C");
        assertThat(result.requirements().getFirst().checks()).extracting(Check::id).containsExactly("A");
    }

    @Test
    void cleanupThatStillNeedsAttentionBlocksPassesButDoesNotHideFailures() {
        var rows = List.of(row(1, "A"), row(2, "A", "B"), row(3));
        var result = evaluate(rows, rows, CleanupStatus.REVIEW_REQUIRED);
        assertThat(result.requirements()).extracting(Entry::reason)
                .containsExactly(Reason.CLEANUP_REQUIRED, Reason.CASE_FAILED, Reason.NO_CASES);
        assertThat(result.passed()).isZero();
    }

    @Test
    void ignoresNewRequirementsAndChangedAssignmentsEvenWhenThereWasAPassingCase() {
        var old = List.of(row(1, "A"), row(2, "A"), row(3, "B"), row(4, "A"));
        var updated = List.of(row(1, "A"),
                new RequirementCases(2, 3, "修改需求", Kind.CONSTRAINT, 1, List.of("A")),
                row(3, "A"), new RequirementCases(4, 2, "重新分配", Kind.CONSTRAINT, 3, List.of("A")),
                row(5, "A"));
        var result = evaluate(updated, old, CleanupStatus.VERIFIED);
        assertThat(result.passed()).isOne();
        assertThat(result.notRun()).isEqualTo(4);
        assertThat(result.requirements()).extracting(Entry::reason).containsExactly(Reason.ALL_PASSED,
                Reason.REQUIREMENT_CHANGED, Reason.MAPPING_CHANGED, Reason.MAPPING_CHANGED, Reason.NOT_IN_RUN);
        assertThat(result.requirements().subList(1, 5)).allMatch(row -> row.checks().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"取消预约的提前通知时间", "首版预算意向", "首版试用时间", "线上自习室预约", "到店签到"})
    void doesNotSuggestUnrelatedCases(String title) {
        assertThat(new RequirementCases(1, 2, title, Kind.CONSTRAINT, 0, List.of()).suggestions()).isEmpty();
    }

    @Test
    void allSuggestionsAreRealOrderedCasesAndNeverAppliedToPreferences() {
        for (var title : List.of("可提前预约的日期范围", "门店营业时间", "选择预约时间和座位", "座位冲突", "取消后释放座位")) {
            var ids = new RequirementCases(1, 2, title, Kind.FEATURE, 0, List.of()).suggestions();
            assertThat(ids).isNotEmpty().isEqualTo(RequirementCases.ordered(ids));
            assertThat(new RequirementCases(1, 2, title, Kind.PREFERENCE, 0, List.of()).suggestions()).isEmpty();
        }
    }

    private static RequirementCases row(long id, String... ids) {
        return new RequirementCases(id, 2, "规则" + id, Kind.CONSTRAINT, ids.length == 0 ? 0 : 1, List.of(ids));
    }

    private static Check check(String id, Status status) {
        return new Check(id, id, SLOT, "预期", status, status.name(), "结果", 5);
    }

    private static CoverageReport evaluate(List<RequirementCases> current, List<RequirementCases> captured,
                                            CleanupStatus cleanup) {
        var manifest = new ApplicationManifest(1, "study-room", 2, "0.2.0", ApplicationManifest.Status.UP, List.of());
        var report = AcceptanceReport.summarize(UUID.randomUUID().toString(), 1, 2, manifest, Instant.now(),
                System.nanoTime(), "S001", SLOT, List.of(check("D", Status.SKIPPED), check("B", Status.FAILED),
                        check("C", Status.BLOCKED), check("A", Status.PASSED)),
                new Cleanup(cleanup, 2, "AVAILABLE", List.of()), new BookingWindowRules.Rule(7, 0, null, null));
        return CoverageReport.evaluate(1, StudyRoomSuite.VERSION, current,
                new AcceptanceHistory.Captured(report, captured), null);
    }
}
