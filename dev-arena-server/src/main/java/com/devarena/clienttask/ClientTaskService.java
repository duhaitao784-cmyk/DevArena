package com.devarena.clienttask;

import java.util.List;

import com.devarena.acceptance.AcceptanceInputs;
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
import com.devarena.project.entity.Project;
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
    private final AcceptanceInputs inputs;
    private final DeliveryHistory deliveries;

    public ClientTaskService(ProjectService projects, ClientTaskMapper tasks, RequirementChangeRequestMapper requests,
                             BookingWindowRules rules, ConversationService conversations,
                             IntegrationService integrations, CoverageService coverage,
                             AcceptanceInputs inputs, DeliveryHistory deliveries) {
        this.projects = projects;
        this.tasks = tasks;
        this.requests = requests;
        this.rules = rules;
        this.conversations = conversations;
        this.integrations = integrations;
        this.coverage = coverage;
        this.inputs = inputs;
        this.deliveries = deliveries;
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

    @Transactional(readOnly = true)
    public DeliveryReview review(long projectId) {
        return DeliveryReview.from(projectId, list(projectId), deliveries);
    }

    private static boolean active(Row row, long changeId) {
        return row.deliveredRunId() == null && (row.requestStatus() == Status.APPROVED
                ? row.requestId() == changeId : row.baseChangeId() == changeId);
    }

    private ClientTask progress(Row row, long changeId, boolean available) {
        var last = deliveries.latest(row.projectId(), row.id());
        if (row.deliveredRunId() != null) {
            return ClientTask.from(row, Stage.DELIVERED, row.deliveredRunId(), last);
        }
        if (!active(row, changeId)) {
            return ClientTask.from(row, Stage.SUPERSEDED, null, last);
        }
        if (row.requestStatus() != Status.APPROVED) {
            Stage stage = row.hasReply() ? Stage.CLARIFIED : Stage.RECEIVED;
            if (row.requestStatus() == Status.PENDING) {
                stage = Stage.PENDING;
            } else if (row.requestStatus() == Status.REJECTED) {
                stage = Stage.REJECTED;
            }
            return ClientTask.from(row, stage, null, last);
        }
        if (last != null && last.status() == DeliveryReceipt.Status.REVIEWING) {
            return ClientTask.from(row, Stage.REVIEWING, null, last);
        }
        if (!available) {
            return ClientTask.from(row, Stage.RETEST, null, last);
        }
        // 同一条需求必须有新规则下两个边界的证据。单靠某次历史通过不能交付。
        var evidence = coverage.evidence(row.projectId());
        var linked = evidence.coverage().requirements().stream()
                .filter(item -> item.requirementId() == row.requirementId()).findFirst();
        if (linked.isEmpty() || !linked.get().caseIds().containsAll(RequirementCases.WINDOW_CASES)) {
            return ClientTask.from(row, Stage.MAPPING, null, last);
        }
        var report = evidence.report();
        if (last != null && report != null && last.runId().equals(report.runId())) {
            var stage = last.status() == DeliveryReceipt.Status.REWORK ? Stage.REWORK : Stage.BLOCKED;
            return ClientTask.from(row, stage, null, last);
        }
        if (eligible(row, changeId, evidence)) {
            return ClientTask.from(row, Stage.READY, report.runId(), last);
        }
        return ClientTask.from(row, Stage.RETEST, null, last);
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

    private static boolean eligible(Row task, long changeId, CoverageService.Evidence evidence) {
        var report = evidence.report();
        return evidence.mismatch() == null && report != null && passed(report)
                && report.ruleChangeId() == changeId && report.maxDaysAhead() == task.toDays()
                && evidence.coverage().requirements().stream().anyMatch(item ->
                        item.requirementId() == task.requirementId() && item.status() == CoverageReport.Status.PASSED
                                && item.caseIds().containsAll(RequirementCases.WINDOW_CASES));
    }

    @Transactional(readOnly = true)
    public List<DeliveryReceipt> history(long projectId, long taskId, int before, int limit) {
        projects.get(projectId);
        require(projectId, taskId);
        return deliveries.history(projectId, taskId, before, limit);
    }

    @Transactional(readOnly = true)
    public DeliveryReceipt receipt(long projectId, long taskId, int attempt) {
        projects.get(projectId);
        require(projectId, taskId);
        return deliveries.find(projectId, taskId, attempt);
    }

    record Submission(ClientTask replay, DeliveryReceipt started, String existingOrder, DeliveryReceipt previous) {
    }

    /** 先在短事务内占用本轮报告。事务提交前不发送试订、模型或通知请求。 */
    @Transactional
    public Submission begin(long projectId, long taskId, String runId) {
        var project = projects.lockWritable(projectId);
        var task = require(projectId, taskId);
        var rule = rules.current(project);
        var last = deliveries.latest(projectId, taskId);
        if (runId.equals(task.deliveredRunId()) || last != null && runId.equals(last.runId())) {
            var current = progress(task, rule.ruleChangeId(), true);
            if (current.stage() == Stage.READY || current.stage() == Stage.RETEST
                    || current.stage() == Stage.MAPPING || current.stage() == Stage.SUPERSEDED) {
                throw changed();
            }
            return new Submission(current, null, null, null);
        }
        if (task.requestStatus() != Status.APPROVED || !active(task, rule.ruleChangeId())
                || last != null && last.status() == DeliveryReceipt.Status.REVIEWING) {
            throw changed();
        }
        var evidence = coverage.evidence(projectId);
        if (!eligible(task, rule.ruleChangeId(), evidence) || !runId.equals(evidence.report().runId())) {
            throw changed();
        }
        var report = evidence.report();
        var snapshot = inputs.capture(projectId, report.integrationVersion(), rule.ruleChangeId());
        var attempt = DeliveryReceipt.start(task, last == null ? 1 : last.attempt() + 1, report, snapshot.plan());
        var self = report.bookingWindow();
        String sample = self == null || self.existingOrders() == null ? null
                : self.existingOrders().get(Integer.toString(task.fromDays()));
        deliveries.begin(attempt);
        return new Submission(null, attempt, sample, last);
    }

    /** 交付期间允许修改规则、重新连接或归档。保留试订证据，但不得用过期结果结单。 */
    @Transactional
    public ClientTask finish(DeliveryReceipt receipt) {
        long projectId = receipt.projectId();
        var project = projects.lock(projectId);
        var task = require(projectId, receipt.taskId());
        boolean writable = project.getStatus() == Project.Status.ACTIVE && projects.hasScenarioVersion(project);
        var rule = writable ? rules.current(project) : null;
        var evidence = writable && active(task, rule.ruleChangeId()) ? coverage.evidence(projectId) : null;
        // 中断时没有完整的清理证据，保留按请求号核实的提示。
        if (receipt.inspection() != null && (evidence == null || !eligible(task, rule.ruleChangeId(), evidence)
                || !receipt.runId().equals(evidence.report().runId()))) {
            receipt = receipt.blocked(DeliveryFeedback.stale());
        }
        deliveries.complete(receipt);
        if (receipt.status() == DeliveryReceipt.Status.PASSED) {
            if (tasks.deliver(projectId, task.id(), receipt.runId()) != 1) {
                throw changed();
            }
            issueNext(projectId, rule, receipt.runId());
        }
        if (writable) {
            projects.touch(projectId);
        }
        var source = requests.activeWindow(projectId);
        return progress(require(projectId, task.id()), source == null ? 0 : source.getId(),
                projects.hasScenarioVersion(project));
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
