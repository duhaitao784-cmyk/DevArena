package com.devarena.clienttask;

import java.util.Arrays;
import java.util.List;

import com.devarena.acceptance.AcceptanceInputs;
import com.devarena.acceptance.BookingWindowRules;
import com.devarena.acceptance.ProjectRunGuard;
import com.devarena.acceptance.StudyRoomPlan;
import com.devarena.common.exception.ApiException;
import com.devarena.integration.model.IntegrationRecord;
import com.devarena.integration.model.StudyRoomAction;
import com.devarena.integration.service.IntegrationService;
import com.devarena.integration.service.StudyRoomService;
import com.devarena.project.entity.Project;
import com.devarena.project.service.ProjectService;
import com.devarena.requirement.mapper.RequirementChangeRequestMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
@Profile("mysql")
public class RegressionService {

    private static final Logger log = LoggerFactory.getLogger(RegressionService.class);

    private final ClientTaskService tasks;
    private final ProjectService projects;
    private final IntegrationService integrations;
    private final BookingWindowRules rules;
    private final RequirementChangeRequestMapper changes;
    private final AcceptanceInputs inputs;
    private final StudyRoomService rooms;
    private final ProjectRunGuard guard;
    private final RegressionMapper records;
    private final TransactionTemplate transactions;
    private final ObjectMapper json;

    public RegressionService(ClientTaskService tasks, ProjectService projects, IntegrationService integrations,
                             BookingWindowRules rules, RequirementChangeRequestMapper changes, AcceptanceInputs inputs,
                             StudyRoomService rooms, ProjectRunGuard guard, RegressionMapper records,
                             TransactionTemplate transactions, ObjectMapper json) {
        this.tasks = tasks;
        this.projects = projects;
        this.integrations = integrations;
        this.rules = rules;
        this.changes = changes;
        this.inputs = inputs;
        this.rooms = rooms;
        this.guard = guard;
        this.records = records;
        this.transactions = transactions;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public RegressionNotebook notebook(long projectId) {
        return notebook(tasks.review(projectId));
    }

    /** 生成评审时直接复用同一快照中的甲方结论，不重复扫描全部交付回执。 */
    public RegressionNotebook notebook(DeliveryReview delivery) {
        long id = delivery.projectId();
        var project = projects.get(id);
        var rule = projects.hasScenarioVersion(project) ? rules.current(project) : null;
        var integration = integrations.get(id);
        var manifest = integration.manifest();
        String unavailable = null;
        if (project.getStatus() != Project.Status.ACTIVE) {
            unavailable = "项目已归档，可回看练习记录。";
        } else if (rule == null) {
            unavailable = "当前项目的场景版本不可用。";
        } else if (integration.status() != IntegrationRecord.Status.CONNECTED || manifest == null) {
            unavailable = "请先绑定学员应用并通过连接检查。";
        } else if (Arrays.stream(StudyRoomAction.values()).anyMatch(a -> !manifest.capabilities().contains(a.name()))) {
            unavailable = "学员应用尚未声明完整的自习室业务能力。";
        }
        return RegressionNotebook.from(delivery, rule, integration.version(),
                manifest == null ? null : manifest.applicationVersion(), unavailable,
                (task, check) -> read(records.latest(id, task, check)));
    }

    @Transactional(readOnly = true)
    public List<RegressionRun> history(long projectId, long taskId, String check, int before, int limit) {
        requireItem(notebook(projectId), taskId, check);
        return records.history(projectId, taskId, check, before, limit).stream().map(this::read).toList();
    }

    @Transactional(readOnly = true)
    public RegressionRun find(long projectId, long taskId, String check, String runId) {
        projects.get(projectId);
        var row = records.find(projectId, runId);
        if (row == null || row.taskId() != taskId || !row.checkId().equals(check)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "REGRESSION_RUN_NOT_FOUND", "当前题目没有这次练习记录");
        }
        return read(row);
    }

    public record Request(String runId, int integrationVersion, long ruleChangeId, int failedAttempt) {
    }

    private record Submission(RegressionRun run, StudyRoomPlan plan, String sample) {
    }

    /** 先提交 RUNNING 占位，网络调用和清理期间不持有项目锁。相同编号只回放原回执。 */
    public RegressionRun run(long projectId, long taskId, String check, Request request) {
        return guard.execute(projectId, ProjectRunGuard.Operation.REGRESSION, () -> {
            var submission = transactions.execute(tx -> begin(projectId, taskId, check, request));
            var started = submission.run();
            if (submission.plan() == null) {
                return started;
            }
            var result = inspect(started, submission);
            try {
                return transactions.execute(tx -> finish(result));
            } catch (RuntimeException ex) {
                log.warn("Regression storage unconfirmed for {} ({})", started.runId(), ex.getClass().getSimpleName());
                throw new SaveFailure(result);
            }
        });
    }

    private Submission begin(long projectId, long taskId, String check, Request request) {
        projects.lockWritable(projectId);
        var prior = read(records.find(projectId, request.runId()));
        if (prior != null) {
            if (prior.taskId() != taskId || !prior.check().equals(check)
                    || prior.integrationVersion() != request.integrationVersion()
                    || prior.ruleChangeId() != request.ruleChangeId() || prior.failedAttempt() != request.failedAttempt()) {
                throw conflict();
            }
            return new Submission(prior, null, null);
        }
        var item = requireItem(notebook(projectId), taskId, check);
        if (item.failed().attempt() != request.failedAttempt()
                || item.latest() != null && item.latest().status() == RegressionRun.Status.RUNNING) {
            throw conflict();
        }
        var snapshot = inputs.capture(projectId, request.integrationVersion(), request.ruleChangeId());
        var started = RegressionRun.start(projectId, item, request, snapshot);
        String sample = null;
        var self = snapshot.manifest().bookingWindow();
        if ("OLD_ORDER".equals(check) && self != null && self.existingOrders() != null
                && self.maxDaysAhead() == started.maxDaysAhead()) {
            var change = changes.activeWindow(projectId);
            if (change != null) {
                sample = self.existingOrders().get(Integer.toString(change.getWindowFromDays()));
            }
        }
        try {
            records.begin(started, json.writeValueAsString(started));
        } catch (DuplicateKeyException ex) {
            throw conflict();
        }
        return new Submission(started, snapshot.plan(), sample);
    }

    private RegressionRun inspect(RegressionRun run, Submission submission) {
        try {
            var evidence = RegressionInspection.execute(rooms, run.projectId(), run.integrationVersion(),
                    run.runId(), submission.plan(), run.check(), submission.sample());
            return run.finish(evidence);
        } catch (RuntimeException ex) {
            log.warn("Regression interrupted for {} ({})", run.runId(), ex.getClass().getSimpleName());
            return run.interrupted();
        }
    }

    private RegressionRun finish(RegressionRun run) {
        var project = projects.lock(run.projectId());
        if (run.inspection() != null && (project.getStatus() != Project.Status.ACTIVE
                || !projects.hasScenarioVersion(project) || rules.current(project).ruleChangeId() != run.ruleChangeId()
                || integrations.get(run.projectId()).version() != run.integrationVersion())) {
            run = run.stale();
        }
        complete(run);
        return run;
    }

    private void complete(RegressionRun run) {
        if (records.finish(run, json.writeValueAsString(run)) != 1) {
            throw conflict();
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recover() {
        for (var pending : records.incomplete()) {
            complete(read(pending).interrupted());
        }
    }

    private RegressionRun read(RegressionMapper.Stored row) {
        if (row == null) {
            return null;
        }
        try {
            var run = json.readValue(row.receipt(), RegressionRun.class);
            if (run != null && run.consistent(row)) {
                return run;
            }
        } catch (JacksonException | IllegalArgumentException ex) {
            // 不回显损坏的回执。
        }
        throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "REGRESSION_RECEIPT_INVALID", "练习回执不完整或无法读取");
    }

    private static RegressionNotebook.Item requireItem(RegressionNotebook notebook, long taskId, String check) {
        return notebook.items().stream().filter(i -> i.taskId() == taskId && i.check().equals(check)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "REGRESSION_NOT_FOUND", "当前项目没有这道错题"));
    }

    private static ApiException conflict() {
        return new ApiException(HttpStatus.CONFLICT, "REGRESSION_CHANGED", "练习编号已使用或返工记录已变化，请刷新错题本");
    }

    static final class SaveFailure extends ApiException {
        final RegressionRun receipt;

        SaveFailure(RegressionRun receipt) {
            super(HttpStatus.SERVICE_UNAVAILABLE, "REGRESSION_SAVE_FAILED", "无法确认练习已保存，请保留清理信息并回查练习记录");
            this.receipt = receipt;
        }
    }
}
