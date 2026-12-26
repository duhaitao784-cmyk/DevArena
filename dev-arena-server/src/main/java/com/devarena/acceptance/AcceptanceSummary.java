package com.devarena.acceptance;

import java.time.Instant;

import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Status;

/** 历史列表只返回摘要，避免在翻页时读取所有用例和待核对的预约编号。 */
public record AcceptanceSummary(String runId, long projectId, int integrationVersion, String applicationVersion,
                                String scenarioId, int scenarioRevision, String suiteVersion, Instant startedAt,
                                long durationMs, Status status, int total, int passed, int failed, int blocked,
                                int skipped, CleanupStatus cleanupStatus) {

    static AcceptanceSummary from(AcceptanceReport report) {
        return new AcceptanceSummary(report.runId(), report.projectId(), report.integrationVersion(),
                report.applicationVersion(), report.scenarioId(), report.scenarioRevision(), report.suiteVersion(),
                report.startedAt(), report.durationMs(), report.status(), report.total(), report.passed(),
                report.failed(), report.blocked(), report.skipped(), report.cleanup().status());
    }
}
