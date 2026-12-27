package com.devarena.incident;

import java.util.List;
import java.util.UUID;

import com.devarena.acceptance.AcceptanceHistory;
import com.devarena.acceptance.AcceptanceReport;
import com.devarena.incident.IncidentReport.Baseline;
import com.devarena.incident.IncidentReview.Scope;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 在同一个只读事务中确定复盘范围、验收基线和各题的最后一份报告。 */
@Service
@Profile("mysql")
@Transactional(readOnly = true)
public class IncidentReviewService {

    private final IncidentPreflightService preflight;
    private final IncidentHistory history;
    private final AcceptanceHistory acceptance;
    private final ScenarioService scenarios;

    public IncidentReviewService(IncidentPreflightService preflight, IncidentHistory history,
                                 AcceptanceHistory acceptance, ScenarioService scenarios) {
        this.preflight = preflight;
        this.history = history;
        this.acceptance = acceptance;
        this.scenarios = scenarios;
    }

    public IncidentReview review(long projectId, UUID asOfRunId) {
        if (asOfRunId != null) {
            return historical(projectId, asOfRunId);
        }
        var snapshot = preflight.snapshot(projectId);
        var check = snapshot.preflight();
        var baseline = snapshot.baseline() == null ? null : baselineOf(snapshot.baseline());
        var runs = baseline == null ? List.<IncidentHistory.ReviewRun>of()
                : history.review(projectId, baseline, check.catalogRevision(), null);
        return IncidentReview.build(projectId, check.scenarioId(), check.scenarioRevision(), check.catalogRevision(),
                Scope.CURRENT, baseline, snapshot.catalog(), check.incidents(), runs);
    }

    private IncidentReview historical(long projectId, UUID asOfRunId) {
        var anchor = history.detail(projectId, asOfRunId);
        var baseline = anchor.baseline();
        UUID acceptanceId;
        try {
            acceptanceId = UUID.fromString(baseline.acceptanceRunId());
        } catch (IllegalArgumentException ex) {
            throw IncidentHistory.unreadable();
        }
        if (!baseline.equals(baselineOf(acceptance.detail(projectId, acceptanceId)))) {
            throw IncidentHistory.unreadable();
        }
        var runs = history.review(projectId, baseline, anchor.catalogRevision(), anchor.runId());
        if (runs.isEmpty() || !anchor.runId().equals(runs.getLast().report().runId())) {
            throw IncidentHistory.unreadable();
        }
        // V9 报告保存了题目和目录版本，没有保存当时未执行的题目。不能拿新目录填补旧版本的缺项。
        var catalog = scenarios.findIncidentCatalog(baseline.scenarioId())
                .filter(c -> c.scenarioRevision() == baseline.scenarioRevision()
                        && c.suiteVersion().equals(baseline.suiteVersion()) && c.revision() == anchor.catalogRevision())
                .orElse(null);
        return IncidentReview.build(projectId, baseline.scenarioId(), baseline.scenarioRevision(), anchor.catalogRevision(),
                catalog == null ? Scope.RECORDED_ONLY : Scope.AS_OF, baseline, catalog, List.of(), runs);
    }

    private static Baseline baselineOf(AcceptanceReport source) {
        return new Baseline(source.runId(), source.integrationVersion(), source.applicationVersion(),
                source.scenarioId(), source.scenarioRevision(), source.suiteVersion());
    }
}
