package com.devarena.incident;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.devarena.acceptance.AcceptanceReport;
import com.devarena.acceptance.StudyRoomSuite;
import com.devarena.incident.IncidentCatalog.Action;
import com.devarena.incident.IncidentCatalog.Incident;
import com.devarena.integration.model.ApplicationManifest;
import com.devarena.integration.model.IntegrationContract;
import com.devarena.integration.model.IntegrationRecord;
import com.devarena.integration.vo.IntegrationResponse;
import com.devarena.project.entity.Project;

/** 基于已保存的接入快照和最近一轮验收做预检。不发起请求，也不推断故障已经发生。 */
public record IncidentPreflight(long projectId, String scenarioId, int scenarioRevision, Integer catalogRevision,
                                int integrationVersion, String latestRunId, boolean executionEnabled,
                                int total, int ready, int blocked, int unsupported, List<Entry> incidents) {

    public enum Status { READY, BLOCKED, UNSUPPORTED }

    public enum Reason {
        PREREQUISITES_MET(Status.READY, "已满足演练前置条件，尚未执行演练"),
        DEPENDENCY_UNAVAILABLE(Status.UNSUPPORTED, "学员应用未声明预约通知能力，请接入模拟通知服务并重新检查连接"),
        PROJECT_ARCHIVED(Status.BLOCKED, "请先恢复训练项目"),
        INTEGRATION_NOT_BOUND(Status.BLOCKED, "请先绑定学员应用"),
        INTEGRATION_NOT_CONNECTED(Status.BLOCKED, "请先检查连接并核对应用清单"),
        MISSING_CAPABILITIES(Status.BLOCKED, "请补齐应用能力并重新检查连接"),
        NO_ACCEPTANCE_RUN(Status.BLOCKED, "请先执行一次自习室自动验收"),
        STALE_ACCEPTANCE(Status.BLOCKED, "最近一轮的版本与当前项目、接入或套件不一致，请重新验收"),
        CLEANUP_REQUIRED(Status.BLOCKED, "请先核对最近一轮的测试预约和座位清理情况"),
        CASES_NOT_PASSED(Status.BLOCKED, "请检查未通过或缺少结果的前置用例，再重新验收");

        final Status status;
        final String message;

        Reason(Status status, String message) {
            this.status = status;
            this.message = message;
        }
    }

    public record Entry(String id, String title, Status status, Reason reason, String message, boolean executionEnabled,
                        List<String> missingCapabilities, List<String> unpassedCaseIds) {
    }

    static IncidentPreflight assess(Project project, IncidentCatalog catalog, IntegrationResponse integration,
                                     AcceptanceReport latest, IncidentExecutors executors) {
        if (catalog == null) {
            return new IncidentPreflight(project.getId(), project.getScenarioId(), project.getScenarioRevision(),
                    null, integration.version(), null, false, 0, 0, 0, 0, List.of());
        }
        var manifest = integration.manifest();
        List<String> missing = manifest == null ? List.of() : StudyRoomSuite.current().requiredCapabilities()
                .stream().filter(capability -> !manifest.capabilities().contains(capability)).toList();
        var reason = prerequisites(project, catalog, integration, latest, missing);
        boolean missingNotifications = manifest != null && integration.status() == IntegrationRecord.Status.CONNECTED
                && !manifest.capabilities().contains(IntegrationContract.RESERVATION_NOTIFICATION);
        Set<String> passed = latest == null ? Set.of() : latest.checks().stream()
                .filter(check -> check.status() == AcceptanceReport.Status.PASSED)
                .map(AcceptanceReport.Check::id).collect(Collectors.toSet());
        var entries = catalog.incidents().stream()
                .map(incident -> check(incident, reason, missing, missingNotifications, passed, executors)).toList();
        int ready = (int) entries.stream().filter(row -> row.status() == Status.READY).count();
        int unsupported = (int) entries.stream().filter(row -> row.status() == Status.UNSUPPORTED).count();
        return new IncidentPreflight(project.getId(), project.getScenarioId(), project.getScenarioRevision(),
                catalog.revision(), integration.version(), latest == null ? null : latest.runId(),
                entries.stream().anyMatch(Entry::executionEnabled),
                entries.size(), ready, entries.size() - ready - unsupported, unsupported, entries);
    }

    private static Reason prerequisites(Project project, IncidentCatalog catalog, IntegrationResponse integration,
                                        AcceptanceReport latest, List<String> missing) {
        if (project.getStatus() == Project.Status.ARCHIVED) {
            return Reason.PROJECT_ARCHIVED;
        }
        if (integration.status() == IntegrationRecord.Status.UNBOUND) {
            return Reason.INTEGRATION_NOT_BOUND;
        }
        var manifest = integration.manifest();
        var contract = IntegrationContract.forScenario(project.getScenarioId(), project.getScenarioRevision());
        if (integration.status() != IntegrationRecord.Status.CONNECTED || manifest == null
                || manifest.status() != ApplicationManifest.Status.UP
                || manifest.protocolVersion() != contract.protocolVersion()
                || !project.getScenarioId().equals(manifest.scenarioId())
                || project.getScenarioRevision() != manifest.scenarioRevision()) {
            return Reason.INTEGRATION_NOT_CONNECTED;
        }
        if (!missing.isEmpty()) {
            return Reason.MISSING_CAPABILITIES;
        }
        if (latest == null) {
            return Reason.NO_ACCEPTANCE_RUN;
        }
        if (!matchesBaseline(project, catalog, integration, latest)) {
            return Reason.STALE_ACCEPTANCE;
        }
        if (latest.cleanup().status() == AcceptanceReport.CleanupStatus.REVIEW_REQUIRED) {
            return Reason.CLEANUP_REQUIRED;
        }
        return Reason.PREREQUISITES_MET;
    }

    /** 归档限制新的演练，仍可复盘版本一致的已存结果。 */
    static boolean matchesBaseline(Project project, IncidentCatalog catalog, IntegrationResponse integration,
                                   AcceptanceReport latest) {
        return latest != null && catalog != null && integration.status() == IntegrationRecord.Status.CONNECTED
                && integration.manifest() != null && latest.projectId() == project.getId()
                && latest.scenarioId().equals(project.getScenarioId())
                && latest.scenarioRevision() == project.getScenarioRevision()
                && latest.integrationVersion() == integration.version()
                && latest.applicationVersion().equals(integration.manifest().applicationVersion())
                && latest.suiteVersion().equals(catalog.suiteVersion());
    }

    private static Entry check(Incident incident, Reason common, List<String> missing, boolean missingNotifications,
                               Set<String> passed, IncidentExecutors executors) {
        Reason reason = common;
        List<String> unpassed = List.of();
        List<String> missingForAction = common == Reason.MISSING_CAPABILITIES ? missing : List.of();
        if (incident.plan().action() == Action.DELAY_NOTIFICATION && missingNotifications
                && common != Reason.PROJECT_ARCHIVED) {
            reason = Reason.DEPENDENCY_UNAVAILABLE;
            missingForAction = List.of(IntegrationContract.RESERVATION_NOTIFICATION);
        } else if (common == Reason.PREREQUISITES_MET) {
            unpassed = incident.baselineCaseIds().stream().filter(id -> !passed.contains(id)).toList();
            if (!unpassed.isEmpty()) {
                reason = Reason.CASES_NOT_PASSED;
            }
        }
        return new Entry(incident.id(), incident.brief().title(), reason.status, reason, reason.message,
                reason.status == Status.READY && executors.supports(incident.plan().action()),
                missingForAction, unpassed);
    }
}
