package com.devarena.review;

import java.util.UUID;

import com.devarena.agent.reviewer.ProjectFeedback;
import com.devarena.agent.reviewer.ProjectFeedback.Mode;
import com.devarena.common.exception.ApiException;
import com.devarena.project.service.ProjectService;
import com.devarena.review.ProjectReport.Page;
import com.devarena.scoring.ProjectScore.Status;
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
public class ProjectReportHistory {

    private static final int FORMAT_VERSION = 1;
    private static final Logger log = LoggerFactory.getLogger(ProjectReportHistory.class);

    private final ProjectService projects;
    private final ProjectReportMapper reports;
    private final ObjectMapper json;

    public ProjectReportHistory(ProjectService projects, ProjectReportMapper reports, ObjectMapper json) {
        this.projects = projects;
        this.reports = reports;
        this.json = json;
    }

    /** 生成完成后只写一行。即使模型等待期间项目有变化，也不重新读取或计算成绩。 */
    void append(String reportId, ProjectFeedback feedback) {
        try {
            reports.insert(feedback.assessment().projectId(), reportId, FORMAT_VERSION, json.writeValueAsString(feedback));
        } catch (DataAccessException | JacksonException ex) {
            log.warn("Unable to confirm project review report storage for {} ({})",
                    reportId, ex.getClass().getSimpleName());
            throw new SaveFailed(reportId, feedback);
        }
    }

    static final class SaveFailed extends ApiException {
        final String reportId;
        final ProjectFeedback feedback;

        SaveFailed(String reportId, ProjectFeedback feedback) {
            super(HttpStatus.SERVICE_UNAVAILABLE, "PROJECT_REPORT_SAVE_FAILED",
                    "评审已生成，无法确认报告已保存。请保留本次结果并按 reportId 核对，重复提交可能再次计费");
            this.reportId = reportId;
            this.feedback = feedback;
        }
    }

    public Page page(long projectId, Mode mode, Status status, UUID after, int limit) {
        if (status != null && status != Status.PARTIAL && status != Status.SCORED) {
            throw ApiException.invalid("评审报告仅支持 PARTIAL 和 SCORED 两种评分状态");
        }
        projects.get(projectId);
        Long before = after == null ? null : anchor(projectId, mode, status, after);
        var rows = reports.list(projectId, mode, status, before, limit + 1);
        var page = rows.stream().limit(limit).toList();
        return new Page(projectId, page, rows.size() > limit ? page.getLast().reportId() : null);
    }

    private long anchor(long projectId, Mode mode, Status status, UUID after) {
        var anchor = reports.anchor(projectId, after.toString());
        if (anchor == null) {
            throw notFound();
        }
        if ((mode != null && mode != anchor.mode()) || (status != null && status != anchor.status())) {
            throw ApiException.invalid("筛选条件与游标不符，请从第一页开始查询");
        }
        return anchor.id();
    }

    /** 仅按已保存的格式恢复报告。历史报告不依赖当前场景、规则、验收记录或模型。 */
    public ProjectReport detail(long projectId, UUID reportId) {
        projects.get(projectId);
        var row = reports.find(projectId, reportId == null ? null : reportId.toString());
        if (row == null) {
            throw notFound();
        }
        return restore(projectId, row);
    }

    public ProjectReportComparison compare(long projectId, UUID fromReportId, UUID toReportId) {
        if (fromReportId.equals(toReportId)) {
            throw ApiException.invalid("请选择两份不同的项目评审报告");
        }
        projects.get(projectId);
        var rows = reports.pair(projectId, fromReportId.toString(), toReportId.toString());
        if (rows.size() != 2) {
            throw notFound();
        }
        if (!rows.getFirst().reportId().equals(fromReportId.toString())) {
            throw ApiException.invalid("请把先保存的报告作为起点，后保存的报告作为终点");
        }
        return ProjectProgress.compare(restore(projectId, rows.getFirst()), restore(projectId, rows.getLast()));
    }

    private ProjectReport restore(long projectId, ProjectReportMapper.Stored row) {
        if (row.formatVersion() != FORMAT_VERSION || row.feedback() == null) {
            throw unreadable();
        }
        try {
            var feedback = json.readValue(row.feedback(), ProjectFeedback.class);
            if (feedback == null || feedback.status() != ProjectFeedback.Status.GENERATED
                    || feedback.assessment() == null || feedback.assessment().projectId() != projectId
                    || feedback.assessment().dimensions() == null || feedback.summary() == null
                    || feedback.delivery() != null && !feedback.delivery().consistent(projectId)
                    || feedback.nextSteps().stream().anyMatch(step ->
                            step.goal() == null || step.action() == null || step.verify() == null)) {
                throw unreadable();
            }
            return new ProjectReport(row.reportId(), projectId, row.createdAt(), row.formatVersion(), feedback);
        } catch (JacksonException ex) {
            throw unreadable();
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PROJECT_REPORT_NOT_FOUND", "当前项目中未找到该评审报告");
    }

    static ApiException unreadable() {
        return new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "PROJECT_REPORT_INVALID", "项目评审报告损坏或格式不受支持");
    }
}
