package com.devarena.clienttask;

import java.util.List;
import java.util.UUID;

import com.devarena.acceptance.AcceptanceReport;
import com.devarena.acceptance.BookingWindowRules;
import com.devarena.acceptance.CoverageReport;
import com.devarena.acceptance.CoverageService;
import com.devarena.acceptance.RequirementCases;
import com.devarena.clienttask.ClientTask.Stage;
import com.devarena.clienttask.ClientTaskMapper.Row;
import com.devarena.common.exception.ApiException;
import com.devarena.conversation.service.ConversationService;
import com.devarena.conversation.vo.ConversationResponse;
import com.devarena.integration.model.IntegrationRecord;
import com.devarena.integration.service.IntegrationService;
import com.devarena.project.service.ProjectService;
import com.devarena.requirement.entity.RequirementChangeRequest.Status;
import com.devarena.requirement.mapper.RequirementChangeRequestMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("mysql")
public class ClientTaskService {

    private final ProjectService projects;
    private final ClientTaskMapper tasks;
    private final RequirementChangeRequestMapper requests;
    private final BookingWindowRules rules;
    private final ConversationService conversations;
    private final IntegrationService integrations;
    private final CoverageService coverage;

    public ClientTaskService(ProjectService projects, ClientTaskMapper tasks, RequirementChangeRequestMapper requests,
                             BookingWindowRules rules, ConversationService conversations,
                             IntegrationService integrations, CoverageService coverage) {
        this.projects = projects;
        this.tasks = tasks;
        this.requests = requests;
        this.rules = rules;
        this.conversations = conversations;
        this.integrations = integrations;
        this.coverage = coverage;
    }

    /** 报告已经保存。只有清理完成且仍然适用的交付才有资格触发来信。 */
    @Transactional
    public void afterAcceptance(AcceptanceReport report) {
        if (!passed(report)) {
            return;
        }
        long projectId = report.projectId();
        var project = projects.lockWritable(projectId);
        var rule = rules.current(project);
        var connection = integrations.get(projectId);
        if (!rule.matches(report) || connection.status() != IntegrationRecord.Status.CONNECTED
                || connection.version() != report.integrationVersion()) {
            return;
        }
        issueNext(projectId, rule, report.runId());
    }

    private void issueNext(long projectId, BookingWindowRules.Rule rule, String runId) {
        var prior = tasks.list(projectId);
        if (prior.stream().anyMatch(row -> active(row, rule.ruleChangeId())) || requests.hasPendingWindow(projectId)) {
            return;
        }
        ClientChallenge.next(rule.maxDaysAhead(), prior).ifPresent(challenge -> {
            tasks.issue(projectId, challenge.name(), challenge.title, challenge.message,
                    rule.ruleChangeId(), challenge.fromDays, challenge.toDays, runId);
            projects.touch(projectId);
        });
    }

    private static boolean passed(AcceptanceReport report) {
        if (report.status() != AcceptanceReport.Status.PASSED || report.passed() != report.total()
                || report.cleanup().status() != AcceptanceReport.CleanupStatus.VERIFIED
                || report.maxDaysAhead() == null || report.ruleChangeId() == null) {
            return false;
        }
        var self = report.bookingWindow();
        if (self == null) {
            return true;
        }
        int days = self.maxDaysAhead() == null ? 7 : self.maxDaysAhead();
        return days == report.maxDaysAhead() && self.results().values().stream().allMatch("PASSED"::equals);
    }

    @Transactional(readOnly = true)
    public List<ClientTask> list(long projectId) {
        var project = projects.get(projectId);
        var rows = tasks.list(projectId);
        if (rows.isEmpty()) {
            return List.of();
        }
        var source = requests.activeWindow(projectId);
        long changeId = source == null ? 0 : source.getId();
        boolean available = projects.hasScenarioVersion(project);
        return rows.stream().map(row -> progress(row, changeId, available)).toList();
    }

    private static boolean active(Row row, long changeId) {
        return row.deliveredRunId() == null && (row.requestStatus() == Status.APPROVED
                ? row.requestId() == changeId : row.baseChangeId() == changeId);
    }

    private ClientTask progress(Row row, long changeId, boolean available) {
        if (row.deliveredRunId() != null) {
            return ClientTask.from(row, Stage.DELIVERED, row.deliveredRunId());
        }
        if (!active(row, changeId)) {
            return ClientTask.from(row, Stage.SUPERSEDED, null);
        }
        if (row.requestStatus() != Status.APPROVED) {
            Stage stage = row.hasReply() ? Stage.CLARIFIED : Stage.RECEIVED;
            if (row.requestStatus() == Status.PENDING) {
                stage = Stage.PENDING;
            } else if (row.requestStatus() == Status.REJECTED) {
                stage = Stage.REJECTED;
            }
            return ClientTask.from(row, stage, null);
        }
        if (!available) {
            return ClientTask.from(row, Stage.RETEST, null);
        }
        // 同一条需求必须有新规则下两个边界的证据。单靠某次历史通过不能交付。
        var evidence = coverage.evidence(row.projectId());
        var linked = evidence.coverage().requirements().stream()
                .filter(item -> item.requirementId() == row.requirementId()).findFirst();
        if (linked.isEmpty() || !linked.get().caseIds().containsAll(RequirementCases.WINDOW_CASES)) {
            return ClientTask.from(row, Stage.MAPPING, null);
        }
        var report = evidence.report();
        if (evidence.mismatch() == null && linked.get().status() == CoverageReport.Status.PASSED
                && passed(report) && report.ruleChangeId() == changeId && report.maxDaysAhead() == row.toDays()) {
            return ClientTask.from(row, Stage.READY, report.runId());
        }
        return ClientTask.from(row, Stage.RETEST, null);
    }

    /** 点击联系才建会话，不插入伪造的问答。重复点击和并发点击复用同一个会话。 */
    @Transactional
    public ConversationResponse contact(long projectId, long taskId) {
        var project = projects.lockWritable(projectId);
        var task = require(projectId, taskId);
        if (task.sessionId() != null) {
            return ConversationResponse.from(conversations.get(projectId, task.sessionId()));
        }
        if (!active(task, rules.current(project).ruleChangeId())) {
            throw changed();
        }
        var conversation = conversations.create(projectId, "王经理 · " + task.title());
        if (tasks.attach(projectId, taskId, conversation.getId()) != 1) {
            throw changed();
        }
        return ConversationResponse.from(conversation);
    }

    @Transactional
    public ClientTask deliver(long projectId, long taskId, UUID runId) {
        var project = projects.lockWritable(projectId);
        var task = require(projectId, taskId);
        var rule = rules.current(project);
        var current = progress(task, rule.ruleChangeId(), true);
        if (current.stage() == Stage.DELIVERED && runId.toString().equals(current.deliveryRunId())) {
            return current;
        }
        if (current.stage() != Stage.READY || !runId.toString().equals(current.deliveryRunId())
                || tasks.deliver(projectId, taskId, runId.toString()) != 1) {
            throw changed();
        }
        projects.touch(projectId);
        issueNext(projectId, rule, runId.toString());
        return ClientTask.from(require(projectId, taskId), Stage.DELIVERED, runId.toString());
    }

    private Row require(long projectId, long taskId) {
        var task = tasks.find(projectId, taskId);
        if (task == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CLIENT_TASK_NOT_FOUND", "当前项目中没有这封甲方来信");
        }
        return task;
    }

    private static ApiException changed() {
        return new ApiException(HttpStatus.CONFLICT, "CLIENT_TASK_CHANGED", "任务或验收依据已变化，请刷新后核对最新进度");
    }
}
