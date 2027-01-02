package com.devarena.clienttask;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.devarena.acceptance.AcceptanceInputs;
import com.devarena.acceptance.ProjectRunGuard;
import com.devarena.clienttask.RegressionBatch.Plan;
import com.devarena.clienttask.RegressionBatch.Previous;
import com.devarena.clienttask.RegressionBatch.Request;
import com.devarena.clienttask.RegressionBatch.Status;
import com.devarena.clienttask.RegressionBatch.Target;
import com.devarena.common.exception.ApiException;
import com.devarena.project.service.ProjectService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
@Profile("mysql")
public class RegressionBatchService {

    private static final Logger log = LoggerFactory.getLogger(RegressionBatchService.class);
    private static final String CHANGED = "项目、审批规则或接入版本已变化。请核对已执行项的清理信息并刷新清单。";

    private final ProjectRunGuard guard;
    private final ProjectService projects;
    private final AcceptanceInputs inputs;
    private final RegressionService exercises;
    private final RegressionMapper runs;
    private final RegressionBatchMapper batches;
    private final TransactionTemplate transactions;
    private final ObjectMapper json;

    public RegressionBatchService(ProjectRunGuard guard, ProjectService projects, AcceptanceInputs inputs,
                                  RegressionService exercises, RegressionMapper runs, RegressionBatchMapper batches,
                                  TransactionTemplate transactions, ObjectMapper json) {
        this.guard = guard;
        this.projects = projects;
        this.inputs = inputs;
        this.exercises = exercises;
        this.runs = runs;
        this.batches = batches;
        this.transactions = transactions;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public List<RegressionBatch> history(long projectId, int before, int limit) {
        projects.get(projectId);
        return batches.history(projectId, before, limit).stream().map(this::read).toList();
    }

    @Transactional(readOnly = true)
    public RegressionBatch find(long projectId, String batchId) {
        projects.get(projectId);
        var row = batches.find(projectId, batchId);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "REGRESSION_BATCH_NOT_FOUND", "当前项目没有这次回归批次");
        }
        return read(row);
    }

    private record Start(Plan plan, RegressionNotebook book, AcceptanceInputs.Snapshot snapshot, RegressionBatch replay) {
    }

    /** 整批占用同一项目的执行权，数据库事务只覆盖选题、单题占位与逐题写回。 */
    public RegressionBatch run(long projectId, Request request) {
        return guard.execute(projectId, ProjectRunGuard.Operation.REGRESSION, () -> {
            var start = transactions.execute(tx -> prepare(projectId, request));
            return start.replay() == null ? execute(start) : start.replay();
        });
    }

    private Start prepare(long projectId, Request request) {
        projects.lockWritable(projectId);
        var prior = batches.find(projectId, request.batchId());
        if (prior != null) {
            var plan = decode(prior);
            if (!plan.matches(request)) {
                throw conflict();
            }
            return new Start(null, null, null, render(prior, plan));
        }
        var book = exercises.notebook(projectId);
        if (book.activeBatchId() != null || book.items().stream().anyMatch(i ->
                i.latest() != null && i.latest().status() == RegressionRun.Status.RUNNING)) {
            throw conflict();
        }
        // 所有选项先一起校验，避免第一个请求写入应用后才发现后面的题目已经失效。
        var targets = new ArrayList<Target>();
        for (var selected : request.items()) {
            var item = RegressionService.requireItem(book, selected.taskId(), selected.check());
            if (item.failed().attempt() != selected.failedAttempt() || item.attempts() != selected.attempts()) {
                throw conflict();
            }
            String runId = UUID.randomUUID().toString();
            targets.add(new Target(selected, runId, previous(projectId, item)));
        }
        var snapshot = inputs.capture(projectId, request.integrationVersion(), request.ruleChangeId());
        var plan = new Plan(projectId, request.batchId(), batches.next(projectId), request.ruleChangeId(),
                snapshot.plan().rule().maxDaysAhead(), request.integrationVersion(), snapshot.manifest().applicationVersion(),
                RegressionBatch.now(), List.copyOf(targets));
        batches.begin(plan, json.writeValueAsString(plan));
        return new Start(plan, book, snapshot, null);
    }

    private Previous previous(long projectId, RegressionNotebook.Item item) {
        var prior = batches.previous(projectId, item.taskId(), item.check());
        if (prior == null) {
            return null;
        }
        var run = exercises.find(projectId, item.taskId(), item.check(), prior.runId());
        return new Previous(prior.batchId(), prior.attempt(), run.status(), run.ruleChangeId(), run.maxDaysAhead(),
                run.integrationVersion(), run.applicationVersion());
    }

    private RegressionBatch execute(Start start) {
        var plan = start.plan();
        var results = new LinkedHashMap<String, RegressionRun>();
        try {
            for (var target : plan.targets()) {
                var submission = transactions.execute(tx -> reserve(start, target));
                if (submission == null) {
                    return transactions.execute(tx -> finish(plan, results, CHANGED));
                }
                // 每题复用单题执行和清理。先保留内存副本，写回事务失败时仍能给学员清理依据。
                var result = exercises.inspect(submission);
                results.put(target.runId(), result);
                var end = transactions.execute(tx -> {
                    boolean current = exercises.current(plan.projectId(), plan.integrationVersion(), plan.ruleChangeId());
                    var saved = exercises.finish(result, current);
                    results.put(target.runId(), saved);
                    if (RegressionChecklist.needsReview(saved)) {
                        return finish(plan, results, "本次试订清理存疑或执行中断，已暂停。请先核实原练习回执。");
                    }
                    if (!current) {
                        return finish(plan, results, CHANGED);
                    }
                    return results.size() == plan.targets().size() ? finish(plan, results, null) : null;
                });
                if (end != null) {
                    return end;
                }
            }
            throw RegressionBatch.invalid();
        } catch (RuntimeException ex) {
            log.warn("Regression batch storage unconfirmed for {} ({})", plan.batchId(), ex.getClass().getSimpleName());
            throw new SaveFailure(plan.render(results, Status.PAUSED, RegressionBatch.now(),
                    "无法确认批次已保存，未启动后续题目。请保留清理信息并按批次编号回查。"));
        }
    }

    private RegressionService.Submission reserve(Start start, Target target) {
        var plan = start.plan();
        if (!exercises.current(plan.projectId(), plan.integrationVersion(), plan.ruleChangeId())) {
            return null;
        }
        var selected = target.selection();
        var item = RegressionService.requireItem(start.book(), selected.taskId(), selected.check());
        var input = new RegressionService.Request(target.runId(), plan.integrationVersion(), plan.ruleChangeId(),
                selected.failedAttempt());
        return exercises.reserve(plan.projectId(), item, input, start.snapshot(), plan.attempt());
    }

    private RegressionBatch finish(Plan plan, Map<String, RegressionRun> results, String reason) {
        var batch = plan.render(results, reason == null ? Status.COMPLETED : Status.PAUSED, RegressionBatch.now(), reason);
        if (batches.finish(batch) != 1) {
            throw conflict();
        }
        return batch;
    }

    private RegressionBatch read(RegressionBatchMapper.Stored row) {
        return render(row, decode(row));
    }

    private RegressionBatch render(RegressionBatchMapper.Stored row, Plan plan) {
        var results = new LinkedHashMap<String, RegressionRun>();
        for (var record : runs.inBatch(row.projectId(), row.attempt())) {
            results.put(record.runId(), exercises.read(record));
        }
        return plan.render(results, row.status(), row.completedAt(), row.reason());
    }

    private Plan decode(RegressionBatchMapper.Stored row) {
        try {
            var plan = json.readValue(row.plan(), Plan.class);
            if (plan != null && plan.consistent(row)) {
                return plan;
            }
        } catch (JacksonException | IllegalArgumentException | NullPointerException ex) {
            // 不回显存储内容。
        }
        throw RegressionBatch.invalid();
    }

    private static ApiException conflict() {
        return new ApiException(HttpStatus.CONFLICT, "REGRESSION_BATCH_CHANGED", "批次编号已使用或练习进度已变化，请刷新回归清单");
    }

    static final class SaveFailure extends ApiException {
        final RegressionBatch receipt;

        SaveFailure(RegressionBatch receipt) {
            super(HttpStatus.SERVICE_UNAVAILABLE, "REGRESSION_BATCH_SAVE_FAILED", receipt.reason());
            this.receipt = receipt;
        }
    }
}
