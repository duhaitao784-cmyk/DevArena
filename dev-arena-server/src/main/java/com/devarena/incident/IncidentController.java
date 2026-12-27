package com.devarena.incident;

import java.util.List;

import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.incident.IncidentCatalog.Incident;
import com.devarena.scenario.model.Scenario;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 这里只投影学员可见的题面，不返回导演计划、判定依据或未披露的业务规则。 */
@RestController
@RequestMapping("/api/v1/scenarios/{scenarioId}/incidents")
public class IncidentController {

    private final ScenarioService scenarios;

    public IncidentController(ScenarioService scenarios) {
        this.scenarios = scenarios;
    }

    public record Menu(String scenarioId, int scenarioRevision, Integer catalogRevision, String suiteVersion,
                       boolean executionEnabled, List<Summary> incidents) {
    }

    public record Summary(String id, String title, Scenario.Difficulty difficulty, String symptom) {
        static Summary from(Incident incident) {
            var brief = incident.brief();
            return new Summary(incident.id(), brief.title(), brief.difficulty(), brief.symptom());
        }
    }

    public record Detail(String scenarioId, int scenarioRevision, int catalogRevision, String id,
                         IncidentCatalog.Brief brief) {
    }

    @GetMapping
    public Menu list(@PathVariable String scenarioId) {
        var scenario = scenarios.findById(scenarioId).orElseThrow(ChatException::scenarioNotFound).scenario();
        return scenarios.findIncidentCatalog(scenarioId)
                .map(catalog -> new Menu(scenarioId, scenario.revision(), catalog.revision(), catalog.suiteVersion(),
                        false, catalog.incidents().stream().map(Summary::from).toList()))
                .orElseGet(() -> new Menu(scenarioId, scenario.revision(), null, null, false, List.of()));
    }

    @GetMapping("/{incidentId}")
    public Detail detail(@PathVariable String scenarioId, @PathVariable String incidentId) {
        scenarios.findById(scenarioId).orElseThrow(ChatException::scenarioNotFound);
        var catalog = scenarios.findIncidentCatalog(scenarioId).orElseThrow(IncidentController::notFound);
        var entry = catalog.incidents().stream().filter(incident -> incident.id().equals(incidentId))
                .findFirst().orElseThrow(IncidentController::notFound);
        return new Detail(scenarioId, catalog.scenarioRevision(), catalog.revision(), entry.id(), entry.brief());
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "INCIDENT_NOT_FOUND", "当前场景没有该故障演练");
    }
}
