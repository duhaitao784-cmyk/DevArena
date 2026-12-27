package com.devarena.review;

import com.devarena.acceptance.CoverageService;
import com.devarena.acceptance.StudyRoomSuite;
import com.devarena.execution.model.ExecutionFilter;
import com.devarena.execution.store.ExecutionStore;
import com.devarena.incident.IncidentReviewService;
import com.devarena.project.entity.Project;
import com.devarena.project.service.ProjectService;
import com.devarena.project.vo.ProjectResponse;
import com.devarena.review.ProjectReview.State;
import com.devarena.review.ProjectReview.Verification;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("mysql")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ProjectReviewService {

    private final ProjectService projects;
    private final ProjectReviewMapper records;
    private final ExecutionStore executions;
    private final CoverageService coverage;
    private final IncidentReviewService incidents;

    public ProjectReviewService(ProjectService projects, ProjectReviewMapper records, ExecutionStore executions,
                                CoverageService coverage, IncidentReviewService incidents) {
        this.projects = projects;
        this.records = records;
        this.executions = executions;
        this.coverage = coverage;
        this.incidents = incidents;
    }

    /** 一次请求共用同一个 MySQL 快照，避免把验收期间新提交的需求或演练混入本次复盘。 */
    public ProjectReview review(long projectId) {
        var project = projects.get(projectId);
        var interviews = records.interviews(projectId);
        var pending = interviews.pending() > 0 ? records.firstPending(projectId) : null;
        var activity = executions.summary(projectId, new ExecutionFilter(null, null, null));
        var requirements = records.requirements(projectId);
        var changes = records.changes(projectId);
        var history = records.history(projectId);
        var verification = verification(project);
        var findings = ReviewFinding.collect(projectId, interviews, pending, requirements, changes, history, verification);
        return new ProjectReview(ProjectResponse.from(project), interviews, activity, requirements, changes, history,
                verification, findings);
    }

    private Verification verification(Project project) {
        if (!projects.hasScenarioVersion(project)) {
            return Verification.unavailable(State.SCENARIO_UNAVAILABLE);
        }
        if (!StudyRoomSuite.current().scenarioId().equals(project.getScenarioId())) {
            return Verification.unavailable(State.NO_SUITE);
        }
        long id = project.getId();
        return Verification.from(coverage.evidence(id), incidents.review(id, null));
    }
}
