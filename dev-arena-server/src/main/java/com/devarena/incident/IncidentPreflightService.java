package com.devarena.incident;

import com.devarena.acceptance.AcceptanceHistory;
import com.devarena.integration.service.IntegrationService;
import com.devarena.project.service.ProjectService;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("mysql")
public class IncidentPreflightService {

    private final ScenarioService scenarios;
    private final ProjectService projects;
    private final IntegrationService integrations;
    private final AcceptanceHistory history;
    private final IncidentExecutors executors;

    public IncidentPreflightService(ScenarioService scenarios, ProjectService projects,
                                    IntegrationService integrations, AcceptanceHistory history,
                                    IncidentExecutors executors) {
        this.scenarios = scenarios;
        this.projects = projects;
        this.integrations = integrations;
        this.history = history;
        this.executors = executors;
    }

    @Transactional(readOnly = true)
    public IncidentPreflight check(long projectId) {
        var project = projects.get(projectId);
        projects.requireScenarioVersion(project);
        var catalog = scenarios.findIncidentCatalog(project.getScenarioId()).orElse(null);
        var integration = integrations.get(projectId);
        var latest = catalog == null ? null : history.latestReport(projectId).orElse(null);
        return IncidentPreflight.assess(project, catalog, integration, latest, executors);
    }
}
