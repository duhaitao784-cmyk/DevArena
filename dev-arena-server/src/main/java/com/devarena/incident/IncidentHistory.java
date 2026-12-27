package com.devarena.incident;

import java.util.List;
import java.util.UUID;

import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.common.exception.ApiException;
import com.devarena.incident.IncidentReport.Baseline;
import com.devarena.incident.IncidentReport.Status;
import com.devarena.incident.IncidentRunMapper.ReviewRow;
import com.devarena.incident.IncidentRunMapper.Summary;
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
public class IncidentHistory {

    private static final Logger log = LoggerFactory.getLogger(IncidentHistory.class);

    private final ProjectService projects;
    private final IncidentRunMapper runs;
    private final ObjectMapper json;

    public IncidentHistory(ProjectService projects, IncidentRunMapper runs, ObjectMapper json) {
        this.projects = projects;
        this.runs = runs;
        this.json = json;
    }

    /** 即使执行期间项目被归档、应用被解绑，也要保存当时的结果和清理回执。 */
    boolean append(IncidentReport report) {
        try {
            runs.insert(report, json.writeValueAsString(report));
            return true;
        } catch (DataAccessException | JacksonException ex) {
            log.warn("Unable to confirm incident report storage for {} ({})",
                    report.runId(), ex.getClass().getSimpleName());
            return false;
        }
    }

    public List<Summary> list(long projectId, String incidentId, Status status, CleanupStatus cleanupStatus,
                              int offset, int limit) {
        projects.get(projectId);
        return runs.list(projectId, incidentId, status, cleanupStatus, offset, limit);
    }

    public IncidentReport detail(long projectId, UUID runId) {
        projects.get(projectId);
        var stored = runs.report(projectId, runId.toString());
        if (stored == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "INCIDENT_RUN_NOT_FOUND", "当前项目中没有该次演练");
        }
        return restore(projectId, runId.toString(), stored);
    }

    record ReviewRun(IncidentReport report, ReviewRow summary) {
    }

    List<ReviewRun> review(long projectId, Baseline baseline, int catalogRevision, String asOfRunId) {
        return runs.review(projectId, baseline.acceptanceRunId(), catalogRevision, asOfRunId).stream().map(row -> {
            var report = restore(projectId, row.runId(), row.report());
            if (!row.incidentId().equals(report.incidentId()) || report.catalogRevision() != catalogRevision
                    || !baseline.equals(report.baseline())) {
                throw unreadable();
            }
            return new ReviewRun(report, row);
        }).toList();
    }

    private IncidentReport restore(long projectId, String runId, String stored) {
        try {
            var report = json.readValue(stored, IncidentReport.class);
            if (report == null || report.projectId() != projectId || !runId.equals(report.runId())
                    || report.incidentId() == null || report.title() == null || report.code() == null
                    || !report.hasCompleteEvidence()) {
                throw unreadable();
            }
            return report;
        } catch (JacksonException ex) {
            throw unreadable();
        }
    }

    static ApiException unreadable() {
        return new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INCIDENT_REPORT_INVALID", "演练报告不完整或无法读取");
    }
}
