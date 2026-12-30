package com.devarena.acceptance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.devarena.acceptance.AcceptanceReport.Check;
import com.devarena.acceptance.AcceptanceReport.Cleanup;
import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Pending;
import com.devarena.common.exception.ApiException;
import org.springframework.http.HttpStatus;

import static com.devarena.acceptance.AcceptanceReport.Status.BLOCKED;
import static com.devarena.acceptance.AcceptanceReport.Status.FAILED;
import static com.devarena.acceptance.AcceptanceReport.Status.PASSED;
import static com.devarena.acceptance.AcceptanceReport.Status.SKIPPED;

/** 按用例 ID 对齐。不同的预约编号、座位、日期和耗时不构成业务结果变化。 */
public record AcceptanceComparison(AcceptanceSummary from, AcceptanceSummary to, int passedDelta, long durationDeltaMs,
                                   int fixed, int regressed, int unchanged, List<Difference> differences,
                                   boolean cleanupChanged, CleanupResult fromCleanup, CleanupResult toCleanup) {

    public enum Change { FIXED, REGRESSED, NOW_BLOCKED, NOW_SKIPPED, RESUMED, CODE_CHANGED, RULE_CHANGED }

    public record Difference(String id, Change change, Check before, Check after) {
    }

    public record CleanupResult(CleanupStatus status, int verifiedCancelled, String seatCheck, List<String> pendingCodes) {
        static CleanupResult of(Cleanup cleanup) {
            return new CleanupResult(cleanup.status(), cleanup.verifiedCancelled(), cleanup.seatCheck(),
                    cleanup.pending().stream().map(Pending::code).sorted().toList());
        }
    }

    static AcceptanceComparison between(AcceptanceReport before, AcceptanceReport after) {
        var from = AcceptanceSummary.from(before);
        var to = AcceptanceSummary.from(after);
        if (from.projectId() != to.projectId() || !from.scenarioId().equals(to.scenarioId())
                || from.scenarioRevision() != to.scenarioRevision() || !from.suiteVersion().equals(to.suiteVersion())) {
            throw incompatible();
        }
        var previous = index(before.checks());
        var current = index(after.checks());
        if (!previous.keySet().equals(current.keySet())) {
            throw incompatible();
        }
        var differences = new ArrayList<Difference>();
        int fixed = 0, regressed = 0;
        for (Check old : previous.values()) {
            Check next = current.get(old.id());
            boolean window = windowCheck(old, from) && windowCheck(next, to);
            if (!window && !old.expected().equals(next.expected())) {
                throw incompatible();
            }
            if (window && from.differentWindow(to)) {
                // 即使两轮都通过，也要列出检查输入变化，不能把这两项统计为代码修复或退化。
                differences.add(new Difference(old.id(), Change.RULE_CHANGED, old, next));
                continue;
            }
            if (old.status() == next.status() && old.code().equals(next.code())) {
                continue;
            }
            Change change = classify(old, next);
            if (change == Change.FIXED) {
                fixed++;
            } else if (change == Change.REGRESSED) {
                regressed++;
            }
            differences.add(new Difference(old.id(), change, old, next));
        }
        var first = CleanupResult.of(before.cleanup());
        var last = CleanupResult.of(after.cleanup());
        return new AcceptanceComparison(from, to, to.passed() - from.passed(), to.durationMs() - from.durationMs(),
                fixed, regressed, previous.size() - differences.size(), List.copyOf(differences),
                !first.equals(last), first, last);
    }

    // 仅放宽这两个参数化用例，且必须与各自快照的预期相符。旧报告保留原来的通用描述。
    private static boolean windowCheck(Check check, AcceptanceSummary summary) {
        var step = switch (check.id()) {
            case "LAST_BOOKABLE_DAY" -> StudyRoomSuite.Step.LAST_BOOKABLE_DAY;
            case "OUTSIDE_WINDOW" -> StudyRoomSuite.Step.OUTSIDE_WINDOW;
            default -> null;
        };
        if (step == null) {
            return false;
        }
        var definition = summary.maxDaysAhead() == null ? step.definition : step.forWindow(summary.maxDaysAhead());
        return definition.expected().equals(check.expected());
    }

    private static Map<String, Check> index(List<Check> checks) {
        var index = new LinkedHashMap<String, Check>();
        for (var check : checks) {
            if (index.put(check.id(), check) != null) {
                throw incompatible();
            }
        }
        return index;
    }

    private static Change classify(Check before, Check after) {
        if (before.status() == after.status()) {
            return Change.CODE_CHANGED;
        }
        if (after.status() == BLOCKED) {
            return Change.NOW_BLOCKED;
        }
        if (after.status() == SKIPPED) {
            return Change.NOW_SKIPPED;
        }
        if (before.status() == FAILED && after.status() == PASSED) {
            return Change.FIXED;
        }
        if (before.status() == PASSED && after.status() == FAILED) {
            return Change.REGRESSED;
        }
        return Change.RESUMED;
    }

    private static ApiException incompatible() {
        return new ApiException(HttpStatus.CONFLICT, "ACCEPTANCE_RUNS_INCOMPATIBLE",
                "两次验收的场景版本、用例版本或检查标准不一致，请分别查看原始报告");
    }
}
