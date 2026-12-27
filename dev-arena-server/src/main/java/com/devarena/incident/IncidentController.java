package com.devarena.incident;

import java.util.List;

import com.devarena.common.exception.ChatException;
import com.devarena.incident.IncidentCatalog.Incident;
import com.devarena.scenario.model.Scenario;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 这里只投影学员可见的题面，不返回导演计划、判定依据或未披露的业务规则。 */
@RestController
@RequestMapping("/api/v1/scenarios/{scenarioId}/incidents")
public class IncidentController {

    private final ScenarioService scenarios;
    private final IncidentExecutors executors;

    public IncidentController(ScenarioService scenarios, IncidentExecutors executors) {
        this.scenarios = scenarios;
        this.executors = executors;
    }

    public record Menu(String scenarioId, int scenarioRevision, Integer catalogRevision, String suiteVersion,
                       boolean executionEnabled, List<Summary> incidents) {
    }

    public record Summary(String id, String title, Scenario.Difficulty difficulty, String symptom,
                          boolean executionEnabled) {
    }

    private Summary summary(Incident incident) {
        var brief = incident.brief();
        return new Summary(incident.id(), brief.title(), brief.difficulty(), brief.symptom(),
                executors.supports(incident.plan().action()));
    }

    public record Detail(String scenarioId, int scenarioRevision, int catalogRevision, String id,
                         IncidentCatalog.Brief brief, boolean executionEnabled) {
    }

    @GetMapping
    public Menu list(@PathVariable String scenarioId) {
        var scenario = scenarios.findById(scenarioId).orElseThrow(ChatException::scenarioNotFound).scenario();
        var catalog = scenarios.findIncidentCatalog(scenarioId).orElse(null);
        if (catalog == null) {
            return new Menu(scenarioId, scenario.revision(), null, null, false, List.of());
        }
        var entries = catalog.incidents().stream().map(this::summary).toList();
        return new Menu(scenarioId, scenario.revision(), catalog.revision(), catalog.suiteVersion(),
                entries.stream().anyMatch(Summary::executionEnabled), entries);
    }

    @GetMapping("/{incidentId}")
    public Detail detail(@PathVariable String scenarioId, @PathVariable String incidentId) {
        scenarios.findById(scenarioId).orElseThrow(ChatException::scenarioNotFound);
        var catalog = scenarios.findIncidentCatalog(scenarioId).orElseThrow(IncidentCatalog::notFound);
        var entry = catalog.require(incidentId);
        return new Detail(scenarioId, catalog.scenarioRevision(), catalog.revision(), entry.id(), entry.brief(),
                executors.supports(entry.plan().action()));
    }
}
