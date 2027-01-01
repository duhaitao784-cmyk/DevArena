package com.devarena.acceptance;

import java.util.UUID;

import com.devarena.acceptance.CoverageReport.Reason;
import com.devarena.common.exception.ApiException;
import com.devarena.integration.model.IntegrationRecord;
import com.devarena.integration.service.IntegrationService;
import com.devarena.project.entity.Project;
import com.devarena.project.service.ProjectService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("mysql")
@Transactional(readOnly = true)
public class CoverageService {

    private final ProjectService projects;
    private final RequirementCaseService mappings;
    private final IntegrationService integrations;
    private final AcceptanceHistory history;
    private final BookingWindowRules rules;

    public CoverageService(ProjectService projects, RequirementCaseService mappings,
                           IntegrationService integrations, AcceptanceHistory history, BookingWindowRules rules) {
        this.projects = projects;
        this.mappings = mappings;
        this.integrations = integrations;
        this.history = history;
        this.rules = rules;
    }

    /** 只看最后保存的一轮，不能跳过较新的失败、阻塞或版本变化去寻找旧的成功记录。 */
    public CoverageReport current(long projectId) {
        return evidence(projectId).coverage();
    }

    /** 交付和覆盖共用同一次读取的报告。项目复盘仍然只取摘要，不复制用例或自测详情。 */
    public record Evidence(AcceptanceReport report, Reason mismatch, CoverageReport coverage) {
        public AcceptanceSummary latest() {
            return report == null ? null : AcceptanceSummary.from(report);
        }
    }

    public Evidence evidence(long projectId) {
        var project = projects.get(projectId);
        RequirementCaseService.requireSuite(project);
        var current = mappings.snapshot(projectId);
        var latest = history.latest(projectId);
        var mismatch = mismatch(project, latest);
        return new Evidence(latest == null ? null : latest.report(), mismatch,
                CoverageReport.evaluate(projectId, StudyRoomSuite.VERSION, current, latest, mismatch));
    }

    private Reason mismatch(Project project, AcceptanceHistory.Captured latest) {
        if (latest == null) {
            return Reason.NO_RUN;
        }
        var report = latest.report();
        if (!report.scenarioId().equals(project.getScenarioId())
                || report.scenarioRevision() != project.getScenarioRevision()) {
            return Reason.SCENARIO_CHANGED;
        }
        if (!StudyRoomSuite.VERSION.equals(report.suiteVersion())) {
            return Reason.SUITE_CHANGED;
        }
        if (!rules.current(project).matches(report)) {
            return Reason.RULE_CHANGED;
        }
        var integration = integrations.get(project.getId());
        if (integration.status() != IntegrationRecord.Status.CONNECTED
                || integration.version() != report.integrationVersion() || integration.manifest() == null
                || !report.applicationVersion().equals(integration.manifest().applicationVersion())) {
            return Reason.INTEGRATION_CHANGED;
        }
        return latest.requirements() == null ? Reason.NO_SNAPSHOT : null;
    }

    /** 历史仅依赖当轮保存的内容，允许解绑、归档和套件升级后回查。 */
    public CoverageReport historical(long projectId, UUID runId) {
        var run = history.captured(projectId, runId);
        if (run.requirements() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "ACCEPTANCE_COVERAGE_UNAVAILABLE",
                    "该次验收没有记录需求快照，无法还原当时的覆盖情况");
        }
        return CoverageReport.evaluate(projectId, run.report().suiteVersion(), run.requirements(), run, null);
    }
}
