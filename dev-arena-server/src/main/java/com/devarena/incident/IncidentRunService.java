package com.devarena.incident;

import java.time.Clock;
import java.util.UUID;

import com.devarena.acceptance.ProjectRunGuard;
import com.devarena.acceptance.StudyRoomPlan;
import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.integration.service.IntegrationService;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
@Profile("mysql")
public class IncidentRunService {

    private final ProjectRunGuard guard;
    private final IncidentPreflightService preflight;
    private final ScenarioService scenarios;
    private final IncidentExecutors executors;
    private final IntegrationService integrations;
    private final IncidentHistory history;
    private final Clock clock;

    public IncidentRunService(ProjectRunGuard guard, IncidentPreflightService preflight, ScenarioService scenarios,
                              IncidentExecutors executors, IntegrationService integrations, IncidentHistory history,
                              Clock clock) {
        this.guard = guard;
        this.preflight = preflight;
        this.scenarios = scenarios;
        this.executors = executors;
        this.integrations = integrations;
        this.history = history;
        this.clock = clock;
    }

    public record Result(IncidentReport report, boolean stored) {
    }

    public Result run(long projectId, String incidentId, int integrationVersion, int catalogRevision,
                      UUID acceptanceRunId) {
        return guard.execute(projectId, ProjectRunGuard.Operation.INCIDENT, () -> {
            // 取得项目执行权后重新预检。这个短只读事务在发出任何外部请求之前结束。
            var current = preflight.check(projectId);
            var catalog = scenarios.findIncidentCatalog(current.scenarioId()).orElseThrow(IncidentCatalog::notFound);
            var incident = catalog.require(incidentId);
            if (catalog.revision() != catalogRevision) {
                throw new ApiException(HttpStatus.CONFLICT, "INCIDENT_CATALOG_CHANGED", "演练目录已更新，请重新预检");
            }
            if (current.integrationVersion() != integrationVersion) {
                throw new ApiException(HttpStatus.CONFLICT, "INTEGRATION_VERSION_CONFLICT", "项目接入已变化，请重新预检");
            }
            var executor = executors.require(incident.plan().action());
            var entry = current.incidents().stream().filter(item -> item.id().equals(incidentId))
                    .findFirst().orElseThrow(IncidentCatalog::notFound);
            if (!entry.executionEnabled()) {
                throw new ApiException(HttpStatus.CONFLICT, entry.reason().name(), entry.message());
            }
            if (!acceptanceRunId.toString().equals(current.latestRunId())) {
                throw new ApiException(HttpStatus.CONFLICT, "ACCEPTANCE_BASELINE_CHANGED", "最近一轮验收已变化，请重新预检");
            }

            var manifest = integrations.requireStudyRoomSuite(projectId, integrationVersion);
            var scenario = scenarios.findById(current.scenarioId()).orElseThrow(ChatException::scenarioNotFound);
            var baseline = new IncidentReport.Baseline(current.latestRunId(), integrationVersion,
                    manifest.applicationVersion(), current.scenarioId(), current.scenarioRevision(), catalog.suiteVersion());
            var context = new IncidentExecutor.Context(projectId, incident, catalogRevision, baseline,
                    StudyRoomPlan.from(scenario, clock).original());
            var report = executor.execute(context);
            return new Result(report, history.append(report));
        });
    }
}
