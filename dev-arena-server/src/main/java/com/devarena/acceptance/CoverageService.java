package com.devarena.acceptance;

import java.util.UUID;

import com.devarena.acceptance.CoverageReport.Reason;
import com.devarena.common.exception.ApiException;
import com.devarena.integration.mapper.IntegrationMapper;
import com.devarena.integration.model.IntegrationRecord;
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
    private final IntegrationMapper integrations;
    private final AcceptanceHistory history;

    public CoverageService(ProjectService projects, RequirementCaseService mappings,
                           IntegrationMapper integrations, AcceptanceHistory history) {
        this.projects = projects;
        this.mappings = mappings;
        this.integrations = integrations;
        this.history = history;
    }

    /** 只看最后保存的一轮，不能跳过较新的失败、阻塞或版本变化去寻找旧的成功记录。 */
    public CoverageReport current(long projectId) {
        var project = projects.get(projectId);
        RequirementCaseService.requireSuite(project);
        var current = mappings.snapshot(projectId);
        var latest = history.latest(projectId);
        return CoverageReport.evaluate(projectId, StudyRoomSuite.VERSION, current, latest, mismatch(project, latest));
    }

    private Reason mismatch(Project project, AcceptanceHistory.Captured latest) {
        if (latest == null) {
            return Reason.NO_RUN;
        }
        if (latest.requirements() == null) {
            return Reason.NO_SNAPSHOT;
        }
        var report = latest.report();
        if (!report.scenarioId().equals(project.getScenarioId())
                || report.scenarioRevision() != project.getScenarioRevision()) {
            return Reason.SCENARIO_CHANGED;
        }
        if (!StudyRoomSuite.VERSION.equals(report.suiteVersion())) {
            return Reason.SUITE_CHANGED;
        }
        var integration = integrations.find(project.getId());
        if (integration == null || integration.status() != IntegrationRecord.Status.CONNECTED
                || integration.version() != report.integrationVersion()) {
            return Reason.INTEGRATION_CHANGED;
        }
        return null;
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
