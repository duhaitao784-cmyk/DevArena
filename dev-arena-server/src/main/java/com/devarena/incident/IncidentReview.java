package com.devarena.incident;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.incident.IncidentHistory.ReviewRun;
import com.devarena.incident.IncidentReport.Baseline;
import com.devarena.incident.IncidentRunMapper.ReviewRow;

/** 每题只计最近一次结果。报告数、触发题数和清理警告是三个独立的统计量。 */
public record IncidentReview(long projectId, String scenarioId, int scenarioRevision, Integer catalogRevision,
                             Scope scope, Baseline baseline, String asOfRunId, Status status, String summary,
                             Integer total, int runCount, int triggered, int passed, int failed, int blocked,
                             Integer notRun, int cleanupReviewCount, List<Entry> incidents,
                             List<Recommendation> recommendations) {

    public enum Scope { CURRENT, AS_OF, RECORDED_ONLY }

    public enum Status { NO_CATALOG, NOT_RUN, PARTIAL, PASSED, FAILED, BLOCKED, REVIEW_REQUIRED }

    public enum Change { RECOVERED, REGRESSED, UNCHANGED, CHANGED }

    /** 同类建议保留目录顺序。 */
    public enum Kind { CLEANUP, FIX, INVESTIGATE, PREPARE, RUN }

    public record Previous(String runId, IncidentReport.Status status, String code, Change change) {
    }

    public record Entry(String incidentId, String title, Status status, String code, String runId,
                        Instant startedAt, Long durationMs, int runCount,
                        Boolean triggered, CleanupStatus cleanupStatus, int cleanupReviewCount, Previous previous,
                        List<String> evidence) {
    }

    public record Recommendation(Kind kind, String incidentId, String runId, String advice) {
    }

    static IncidentReview build(long projectId, String scenarioId, int scenarioRevision, Integer catalogRevision,
                                Scope scope, Baseline baseline, IncidentCatalog catalog,
                                List<IncidentPreflight.Entry> checks, List<ReviewRun> runs) {
        var entries = new ArrayList<Entry>();
        var advice = new ArrayList<Recommendation>();
        if (scope == Scope.RECORDED_ONLY) {
            for (var run : runs) {
                entries.add(analyze(run, advice));
            }
        } else if (catalog != null) {
            var preflight = checks.stream().collect(Collectors.toMap(IncidentPreflight.Entry::id, Function.identity()));
            Map<String, ReviewRun> byTopic = runs.stream()
                    .collect(Collectors.toMap(run -> run.report().incidentId(), Function.identity()));
            for (var topic : catalog.incidents()) {
                var run = byTopic.remove(topic.id());
                if (run == null) {
                    entries.add(missing(topic, preflight.get(topic.id()), advice));
                } else {
                    if (!matchesPlan(run.report(), topic.plan())) {
                        throw IncidentHistory.unreadable();
                    }
                    entries.add(analyze(run, advice));
                }
            }
            if (!byTopic.isEmpty()) {
                throw IncidentHistory.unreadable();
            }
        }

        int passed = count(entries, Status.PASSED);
        int failed = count(entries, Status.FAILED);
        int blocked = count(entries, Status.BLOCKED);
        int triggered = (int) entries.stream().filter(e -> Boolean.TRUE.equals(e.triggered())).count();
        Integer total = scope == Scope.RECORDED_ONLY ? null : entries.size();
        Integer missing = total == null ? null : total - runs.size();
        int reviews = entries.stream().mapToInt(Entry::cleanupReviewCount).sum();
        int count = entries.stream().mapToInt(Entry::runCount).sum();
        var last = runs.isEmpty() ? null : runs.getLast().report().runId();
        var status = overall(total, runs.size(), failed, blocked, reviews);
        advice.sort(Comparator.comparing(Recommendation::kind));
        return new IncidentReview(projectId, scenarioId, scenarioRevision, catalogRevision, scope, baseline,
                last, status, summary(status, passed, failed, blocked, missing, reviews), total, count, triggered,
                passed, failed, blocked, missing, reviews, List.copyOf(entries), List.copyOf(advice));
    }

    private static boolean matchesPlan(IncidentReport report, IncidentCatalog.Plan plan) {
        return switch (plan.action()) {
            case RETRY_CREATE -> report.race() == null && report.notification() == null
                    && report.plannedAttempts() == plan.attempts();
            case RACE_SEAT -> report.race() != null && report.race().participants() == plan.participants();
            case DELAY_NOTIFICATION -> report.notification() != null && report.notification().delayMs() == plan.delayMs();
        };
    }

    private static Entry missing(IncidentCatalog.Incident topic, IncidentPreflight.Entry check,
                                 List<Recommendation> advice) {
        String reason = check == null ? "NO_RECORD_AS_OF" : check.reason().name();
        if (check == null) {
            advice.add(new Recommendation(Kind.PREPARE, topic.id(), null, "截至所选演练尚无记录。补测前请查看当前项目预检。"));
        } else if (check.executionEnabled()) {
            advice.add(new Recommendation(Kind.RUN, topic.id(), null, "前置检查已通过，可执行这道演练并核对回执。"));
        } else {
            String detail = check.message();
            if (!check.missingCapabilities().isEmpty()) {
                detail += "。缺少 " + String.join("、", check.missingCapabilities());
            }
            if (!check.unpassedCaseIds().isEmpty()) {
                detail += "。请核对 " + String.join("、", check.unpassedCaseIds());
            }
            advice.add(new Recommendation(Kind.PREPARE, topic.id(), null, detail + "。"));
        }
        return new Entry(topic.id(), topic.brief().title(), Status.NOT_RUN, reason, null, null, null, 0, null,
                null, 0, null, List.of());
    }

    private static Entry analyze(ReviewRun run, List<Recommendation> advice) {
        var report = run.report();
        var row = run.summary();
        if (row.reviewCount() > 0) {
            advice.add(new Recommendation(Kind.CLEANUP, report.incidentId(), row.lastReviewRunId(),
                    "本题有 " + row.reviewCount() + " 份报告标记清理待核对。先检查原报告的待处理请求和座位状态，"
                            + "确认归属后再处理，勿直接重发写入。"));
        }
        if (report.status() != IncidentReport.Status.PASSED && !"CLEANUP_REQUIRED".equals(report.code())) {
            var kind = report.status() == IncidentReport.Status.FAILED ? Kind.FIX : Kind.INVESTIGATE;
            advice.add(new Recommendation(kind, report.incidentId(), report.runId(), IncidentAnalysis.advice(report)));
        }
        return new Entry(report.incidentId(), report.title(), Status.valueOf(report.status().name()),
                report.code(), report.runId(), report.startedAt(), report.durationMs(), row.runCount(),
                report.triggered(), report.cleanup().status(),
                row.reviewCount(), previous(report, row), IncidentAnalysis.evidence(report));
    }

    private static Previous previous(IncidentReport report, ReviewRow row) {
        if (row.previousRunId() == null) {
            return null;
        }
        var before = row.previousStatus();
        var after = report.status();
        Change change;
        if (before == IncidentReport.Status.FAILED && after == IncidentReport.Status.PASSED) {
            change = Change.RECOVERED;
        } else if (before == IncidentReport.Status.PASSED && after == IncidentReport.Status.FAILED) {
            change = Change.REGRESSED;
        } else if (before == after && report.code().equals(row.previousCode())) {
            change = Change.UNCHANGED;
        } else {
            change = Change.CHANGED;
        }
        return new Previous(row.previousRunId(), before, row.previousCode(), change);
    }

    private static int count(List<Entry> entries, Status status) {
        return (int) entries.stream().filter(e -> e.status() == status).count();
    }

    private static Status overall(Integer total, int recorded, int failed, int blocked, int reviews) {
        if (recorded == 0) {
            return total != null && total == 0 ? Status.NO_CATALOG : Status.NOT_RUN;
        }
        if (reviews > 0) {
            return Status.REVIEW_REQUIRED;
        }
        if (failed > 0) {
            return Status.FAILED;
        }
        if (blocked > 0) {
            return Status.BLOCKED;
        }
        return total == null || recorded < total ? Status.PARTIAL : Status.PASSED;
    }

    private static String summary(Status status, int passed, int failed, int blocked, Integer missing, int reviews) {
        if (status == Status.NO_CATALOG) {
            return "当前场景没有演练目录。";
        }
        var counts = "通过 " + passed + " 题，失败 " + failed + " 题，阻塞 " + blocked + " 题";
        counts += missing == null ? "。原目录不可用，仅统计有记录的题目。" : "，未执行 " + missing + " 题。";
        if (reviews > 0) {
            counts += "有 " + reviews + " 份报告留下清理警告，请先按原记录核对。";
        }
        if (status == Status.PASSED) {
            counts += "各题最近一次均已验证故障触发、业务结果和清理。";
        }
        return counts;
    }
}
