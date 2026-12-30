package com.devarena.acceptance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.devarena.acceptance.AcceptanceReport.Check;
import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.requirement.entity.Requirement.Kind;

/** 覆盖率只衡量已分配用例的需求比例。通过与否由本条需求的实际检查结果决定。 */
public record CoverageReport(long projectId, String suiteVersion, String runId, Integer runIntegrationVersion,
                             String applicationVersion, AcceptanceReport.Status runStatus, CleanupStatus cleanupStatus,
                             int total, int covered, BigDecimal coverageRate, int passed, int failed, int blocked,
                             int notRun, int uncovered, List<Entry> requirements) {

    public enum Status { UNCOVERED, NOT_RUN, PASSED, FAILED, BLOCKED }

    public enum Reason {
        NO_CASES, NO_RUN, NO_SNAPSHOT, SCENARIO_CHANGED, SUITE_CHANGED, RULE_CHANGED, INTEGRATION_CHANGED,
        NOT_IN_RUN, REQUIREMENT_CHANGED, MAPPING_CHANGED,
        CASE_FAILED, CASE_MISSING, CASE_BLOCKED, CASE_SKIPPED, CLEANUP_REQUIRED, ALL_PASSED
    }

    public record Entry(long requirementId, int requirementVersion, String title, Kind kind, int mappingVersion,
                        List<String> caseIds, Status status, Reason reason, List<Check> checks) {
    }

    static CoverageReport evaluate(long projectId, String suiteVersion, List<RequirementCases> scope,
                                   AcceptanceHistory.Captured run, Reason mismatch) {
        var report = run == null ? null : run.report();
        var captured = new HashMap<Long, RequirementCases>();
        var checks = new HashMap<String, Check>();
        if (mismatch == null) {
            run.requirements().forEach(row -> captured.put(row.requirementId(), row));
            report.checks().forEach(check -> checks.put(check.id(), check));
        }
        var cleanup = report == null ? null : report.cleanup().status();
        var entries = scope.stream().map(row -> assess(row, captured.get(row.requirementId()),
                mismatch, checks, cleanup)).toList();
        var counts = new EnumMap<Status, Integer>(Status.class);
        entries.forEach(row -> counts.merge(row.status(), 1, Integer::sum));
        int uncovered = counts.getOrDefault(Status.UNCOVERED, 0);
        int covered = entries.size() - uncovered;
        var rate = entries.isEmpty() ? BigDecimal.ZERO : BigDecimal.valueOf(100L * covered)
                .divide(BigDecimal.valueOf(entries.size()), 2, RoundingMode.HALF_UP);
        return new CoverageReport(projectId, suiteVersion, report == null ? null : report.runId(),
                report == null ? null : report.integrationVersion(), report == null ? null : report.applicationVersion(),
                report == null ? null : report.status(), cleanup, entries.size(), covered, rate,
                counts.getOrDefault(Status.PASSED, 0), counts.getOrDefault(Status.FAILED, 0),
                counts.getOrDefault(Status.BLOCKED, 0), counts.getOrDefault(Status.NOT_RUN, 0), uncovered, entries);
    }

    private static Entry assess(RequirementCases row, RequirementCases captured, Reason mismatch,
                                Map<String, Check> checks, CleanupStatus cleanup) {
        if (row.caseIds().isEmpty()) {
            return entry(row, Status.UNCOVERED, Reason.NO_CASES, List.of());
        }
        if (mismatch != null) {
            return entry(row, Status.NOT_RUN, mismatch, List.of());
        }
        if (captured == null) {
            return entry(row, Status.NOT_RUN, Reason.NOT_IN_RUN, List.of());
        }
        if (row.requirementVersion() != captured.requirementVersion()) {
            return entry(row, Status.NOT_RUN, Reason.REQUIREMENT_CHANGED, List.of());
        }
        if (row.mappingVersion() != captured.mappingVersion() || !row.caseIds().equals(captured.caseIds())) {
            return entry(row, Status.NOT_RUN, Reason.MAPPING_CHANGED, List.of());
        }

        var results = row.caseIds().stream().filter(checks::containsKey).map(checks::get).toList();
        if (results.stream().anyMatch(check -> check.status() == AcceptanceReport.Status.FAILED)) {
            return entry(row, Status.FAILED, Reason.CASE_FAILED, results);
        }
        if (results.size() != row.caseIds().size()) {
            return entry(row, Status.BLOCKED, Reason.CASE_MISSING, results);
        }
        if (results.stream().anyMatch(check -> check.status() == AcceptanceReport.Status.BLOCKED)) {
            return entry(row, Status.BLOCKED, Reason.CASE_BLOCKED, results);
        }
        if (results.stream().anyMatch(check -> check.status() == AcceptanceReport.Status.SKIPPED)) {
            return entry(row, Status.BLOCKED, Reason.CASE_SKIPPED, results);
        }
        if (cleanup == CleanupStatus.REVIEW_REQUIRED) {
            return entry(row, Status.BLOCKED, Reason.CLEANUP_REQUIRED, results);
        }
        return entry(row, Status.PASSED, Reason.ALL_PASSED, results);
    }

    private static Entry entry(RequirementCases row, Status status, Reason reason, List<Check> checks) {
        return new Entry(row.requirementId(), row.requirementVersion(), row.title(), row.kind(), row.mappingVersion(),
                row.caseIds(), status, reason, checks);
    }
}
