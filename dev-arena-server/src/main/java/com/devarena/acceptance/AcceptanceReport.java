package com.devarena.acceptance;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

import com.devarena.integration.model.ApplicationManifest;
import com.devarena.integration.model.BookingWindowResult;
import com.fasterxml.jackson.annotation.JsonInclude;

/** 本次验收的可核对证据。仅包含平台生成的描述和校验过的业务编号。 */
public record AcceptanceReport(String runId, long projectId, int integrationVersion, String applicationVersion,
                               String scenarioId, int scenarioRevision, String suiteVersion, Instant startedAt,
                               long durationMs, Status status, String seatId, Slot slot, int total, int passed,
                               int failed, int blocked, int skipped, List<Check> checks, Cleanup cleanup,
                               @JsonInclude(JsonInclude.Include.NON_NULL) BookingWindowResult bookingWindow,
                               @JsonInclude(JsonInclude.Include.NON_NULL) Integer maxDaysAhead,
                               @JsonInclude(JsonInclude.Include.NON_NULL) Long ruleChangeId) {

    public enum Status { PASSED, FAILED, BLOCKED, SKIPPED }

    public enum CleanupStatus { NOT_NEEDED, VERIFIED, REVIEW_REQUIRED }

    public record Slot(String date, String startTime, String endTime) {
    }

    public record Check(String id, String title, Slot slot, String expected, Status status, String code, String actual,
                        long durationMs) {
    }

    public record Pending(String customerId, String requestId, String reservationId, Slot slot, String code) {
    }

    public record Cleanup(CleanupStatus status, int verifiedCancelled, String seatCheck, List<Pending> pending) {
        public Cleanup {
            pending = List.copyOf(pending);
        }
    }

    static AcceptanceReport summarize(String runId, long projectId, int version, ApplicationManifest manifest,
                                      Instant startedAt, long start, String seatId, Slot slot,
                                      List<Check> checks, Cleanup cleanup, BookingWindowRules.Rule rule) {
        var result = count(checks, cleanup.status());
        return new AcceptanceReport(runId, projectId, version, manifest.applicationVersion(), manifest.scenarioId(),
                manifest.scenarioRevision(), StudyRoomSuite.VERSION, startedAt,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), result.status(), seatId, slot, checks.size(),
                result.passed(), result.failed(), result.blocked(), result.skipped(), List.copyOf(checks), cleanup,
                manifest.bookingWindow(), rule.maxDaysAhead(), rule.ruleChangeId());
    }

    record Counts(Status status, int passed, int failed, int blocked, int skipped) {
    }

    /** 写入和复盘都以逐项回执为准，防止报告摘要与实际检查结果矛盾。 */
    static Counts count(List<Check> checks, CleanupStatus cleanup) {
        int passed = 0, failed = 0, blocked = 0, skipped = 0;
        for (Check check : checks) {
            switch (check.status()) {
                case PASSED -> passed++;
                case FAILED -> failed++;
                case BLOCKED -> blocked++;
                case SKIPPED -> skipped++;
            }
        }
        Status status = Status.PASSED;
        if (failed > 0) {
            status = Status.FAILED;
        } else if (blocked > 0 || skipped > 0 || cleanup == CleanupStatus.REVIEW_REQUIRED) {
            status = Status.BLOCKED;
        }
        return new Counts(status, passed, failed, blocked, skipped);
    }
}
