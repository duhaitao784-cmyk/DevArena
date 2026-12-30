package com.devarena.incident;

import com.devarena.acceptance.AcceptanceHistory;
import com.devarena.acceptance.AcceptanceReport;
import com.devarena.acceptance.BookingWindowRules;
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
    private final BookingWindowRules rules;

    public IncidentPreflightService(ScenarioService scenarios, ProjectService projects,
                                    IntegrationService integrations, AcceptanceHistory history,
                                    IncidentExecutors executors, BookingWindowRules rules) {
        this.scenarios = scenarios;
        this.projects = projects;
        this.integrations = integrations;
        this.history = history;
        this.executors = executors;
        this.rules = rules;
    }

    @Transactional(readOnly = true)
    public IncidentPreflight check(long projectId) {
        return snapshot(projectId).preflight();
    }

    record Snapshot(IncidentCatalog catalog, IncidentPreflight preflight, AcceptanceReport baseline) {
    }

    /** 复盘与预检共用本项目的最新验收和接入版本，不回退到较早的成功报告。 */
    Snapshot snapshot(long projectId) {
        var project = projects.get(projectId);
        projects.requireScenarioVersion(project);
        var catalog = scenarios.findIncidentCatalog(project.getScenarioId()).orElse(null);
        var integration = integrations.get(projectId);
        var latest = catalog == null ? null : history.latestReport(projectId).orElse(null);
        boolean matches = IncidentPreflight.matchesBaseline(project, catalog, integration, latest)
                && rules.current(project).matches(latest);
        var result = IncidentPreflight.assess(project, catalog, integration, latest, matches, executors);
        return new Snapshot(catalog, result, matches ? latest : null);
    }
}
