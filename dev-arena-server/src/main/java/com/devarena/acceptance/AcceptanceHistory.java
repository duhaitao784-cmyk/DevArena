package com.devarena.acceptance;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.devarena.acceptance.AcceptanceReport.Check;
import com.devarena.acceptance.AcceptanceReport.Cleanup;
import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.acceptance.AcceptanceReport.Status;
import com.devarena.common.exception.ApiException;
import com.devarena.integration.model.BookingWindowResult;
import com.devarena.project.service.ProjectService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
@Profile("mysql")
public class AcceptanceHistory {

    private static final Logger log = LoggerFactory.getLogger(AcceptanceHistory.class);

    private final ProjectService projects;
    private final AcceptanceRunMapper runs;
    private final ObjectMapper json;

    public AcceptanceHistory(ProjectService projects, AcceptanceRunMapper runs, ObjectMapper json) {
        this.projects = projects;
        this.runs = runs;
        this.json = json;
    }

    /** 只写一行。执行期间即使解绑或归档，也要保留原版本的阻塞结果和清理回执。 */
    boolean append(AcceptanceReport report, List<RequirementCases> requirements) {
        try {
            var evidence = new Evidence(report.seatId(), report.slot(), report.checks(), report.cleanup(),
                    report.bookingWindow());
            runs.insert(report, json.writeValueAsString(evidence), json.writeValueAsString(requirements));
            return true;
        } catch (DataAccessException | JacksonException ex) {
            // 已经操作过学员应用，不能为了保存报告而重跑业务，也不能丢掉调用者需要的清理信息。
            log.warn("Unable to confirm acceptance report storage for {} ({})",
                    report.runId(), ex.getClass().getSimpleName());
            return false;
        }
    }

    public List<AcceptanceSummary> list(long projectId, Status status, CleanupStatus cleanupStatus,
                                         String applicationVersion, int offset, int limit) {
        if (status == Status.SKIPPED) {
            throw ApiException.invalid("SKIPPED 仅用于单项检查，不能用于筛选整轮验收");
        }
        projects.get(projectId);
        return runs.list(projectId, status, cleanupStatus, applicationVersion, offset, limit);
    }

    public AcceptanceReport detail(long projectId, UUID runId) {
        projects.get(projectId);
        return read(projectId, runId).report();
    }

    record Captured(AcceptanceReport report, List<RequirementCases> requirements) {
    }

    Captured latest(long projectId) {
        return latestReport(projectId).map(this::captured).orElse(null);
    }

    /** 按项目读取最近保存的一轮。演练预检只需要原始报告，不依赖需求快照。 */
    public Optional<AcceptanceReport> latestReport(long projectId) {
        return Optional.ofNullable(runs.latest(projectId)).map(summary -> restore(summary).report());
    }

    Captured captured(long projectId, UUID runId) {
        return captured(detail(projectId, runId));
    }

    private Captured captured(AcceptanceReport report) {
        // 仅覆盖查询需要这份快照。旧报告的详情、对比仍使用原始证据。
        var snapshot = runs.requirements(report.projectId(), report.runId());
        if (snapshot == null) {
            return new Captured(report, null);
        }
        try {
            var rows = json.readValue(snapshot, RequirementCases[].class);
            var ids = new HashSet<Long>();
            for (var row : rows) {
                if (row == null || !ids.add(row.requirementId())) {
                    throw unreadable();
                }
            }
            return new Captured(report, List.of(rows));
        } catch (JacksonException ex) {
            throw unreadable();
        }
    }

    public AcceptanceComparison compare(long projectId, UUID fromRunId, UUID toRunId) {
        if (fromRunId.equals(toRunId)) {
            throw ApiException.invalid("请指定两次不同的验收");
        }
        projects.get(projectId);
        var from = read(projectId, fromRunId);
        var to = read(projectId, toRunId);
        if (from.id() >= to.id()) {
            throw ApiException.invalid("请将较早保存的验收作为起点，较晚保存的验收作为目标");
        }
        return AcceptanceComparison.between(from.report(), to.report());
    }

    private Stored read(long projectId, UUID runId) {
        var summary = runs.find(projectId, runId.toString());
        if (summary == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ACCEPTANCE_RUN_NOT_FOUND", "当前项目中未找到该次验收");
        }
        return restore(summary);
    }

    private Stored restore(AcceptanceSummary summary) {
        var payload = runs.payload(summary.projectId(), summary.runId());
        if (payload == null) {
            throw unreadable();
        }
        try {
            var evidence = json.readValue(payload.evidence(), Evidence.class);
            if (evidence == null || evidence.cleanup() == null || evidence.cleanup().status() != summary.cleanupStatus()
                    || evidence.slot() == null || evidence.checks() == null || evidence.checks().size() != summary.total()) {
                throw unreadable();
            }
            // 需求覆盖和演练预检都根据编号判断结果，不能让同一编号的后一个结果覆盖前一个。
            var ids = new HashSet<String>();
            for (var check : evidence.checks()) {
                if (check == null || check.id() == null || check.status() == null || !ids.add(check.id())) {
                    throw unreadable();
                }
            }
            var expected = new AcceptanceReport.Counts(summary.status(), summary.passed(), summary.failed(),
                    summary.blocked(), summary.skipped());
            if (!expected.equals(AcceptanceReport.count(evidence.checks(), summary.cleanupStatus()))) {
                throw unreadable();
            }
            return new Stored(payload.id(), evidence.restore(summary));
        } catch (JacksonException ex) {
            throw unreadable();
        }
    }

    private static ApiException unreadable() {
        return new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "ACCEPTANCE_REPORT_INVALID",
                "验收报告数据不完整或无法读取");
    }

    private record Stored(long id, AcceptanceReport report) {
    }

    private record Evidence(String seatId, Slot slot, List<Check> checks, Cleanup cleanup,
                            BookingWindowResult bookingWindow) {
        AcceptanceReport restore(AcceptanceSummary row) {
            return new AcceptanceReport(row.runId(), row.projectId(), row.integrationVersion(), row.applicationVersion(),
                    row.scenarioId(), row.scenarioRevision(), row.suiteVersion(), row.startedAt(), row.durationMs(),
                    row.status(), seatId, slot, row.total(), row.passed(), row.failed(), row.blocked(), row.skipped(),
                    List.copyOf(checks), cleanup, bookingWindow, row.maxDaysAhead(), row.ruleChangeId());
        }
    }
}
