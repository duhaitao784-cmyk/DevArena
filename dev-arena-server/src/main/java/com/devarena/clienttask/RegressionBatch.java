package com.devarena.clienttask;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.devarena.clienttask.RegressionNotebook.Key;
import com.devarena.common.exception.ApiException;
import org.springframework.http.HttpStatus;

/** 批次保存原始选题顺序和比较基准。执行状态来自同一份单题回执，不重算旧批次的现行风险。 */
public record RegressionBatch(long projectId, String batchId, int attempt, long ruleChangeId, int maxDaysAhead,
                              int integrationVersion, String applicationVersion, Instant startedAt, Instant completedAt,
                              Status status, String reason, int passed, int failed, int blocked, int skipped,
                              List<Item> items) {

    static final int MAX_ITEMS = 21;

    public enum Status { RUNNING, COMPLETED, PAUSED }
    public enum Outcome { RUNNING, PASSED, FAILED, BLOCKED, SKIPPED }

    public record Selection(long taskId, String check, int failedAttempt, int attempts) {
        Key key() {
            return new Key(taskId, check);
        }
    }

    public record Request(String batchId, int integrationVersion, long ruleChangeId, List<Selection> items) {
        public Request {
            items = List.copyOf(items);
            if (items.isEmpty() || items.size() > MAX_ITEMS
                    || items.stream().map(Selection::key).distinct().count() != items.size()) {
                throw ApiException.invalid("请选择 1 至 21 个不同的返工项");
            }
        }
    }

    public record Previous(String batchId, int attempt, RegressionRun.Status status, long ruleChangeId,
                           int maxDaysAhead, int integrationVersion, String applicationVersion) {
    }

    public record Item(long taskId, String check, int failedAttempt, int attempts, String runId,
                       Outcome status, RegressionRun run, Previous previous) {
        Selection selection() {
            return new Selection(taskId, check, failedAttempt, attempts);
        }
    }

    record Target(Selection selection, String runId, Previous previous) {
    }

    record Plan(long projectId, String batchId, int attempt, long ruleChangeId, int maxDaysAhead,
                int integrationVersion, String applicationVersion, Instant startedAt, List<Target> targets) {

        boolean matches(Request request) {
            return integrationVersion == request.integrationVersion() && ruleChangeId == request.ruleChangeId()
                    && targets.stream().map(Target::selection).toList().equals(request.items());
        }

        boolean consistent(RegressionBatchMapper.Stored row) {
            if (projectId != row.projectId() || attempt != row.attempt() || !row.batchId().equals(batchId)
                    || startedAt == null || maxDaysAhead < 1 || maxDaysAhead > 30 || integrationVersion < 1
                    || ruleChangeId < 1 || applicationVersion == null || targets == null
                    || targets.isEmpty() || targets.size() > MAX_ITEMS) {
                return false;
            }
            var keys = new HashSet<Key>();
            var ids = new HashSet<String>();
            for (var target : targets) {
                var item = target.selection();
                var prior = target.previous();
                if (item == null || item.taskId() < 1 || item.failedAttempt() < 1 || item.attempts() < 0
                        || !keys.add(item.key()) || !ids.add(target.runId())
                        || !UUID.fromString(target.runId()).toString().equals(target.runId())) {
                    return false;
                }
                RegressionInspection.steps(item.check());
                if (prior != null && (prior.attempt() < 1 || prior.attempt() >= attempt || prior.status() == null
                        || prior.status() == RegressionRun.Status.RUNNING || prior.integrationVersion() < 1
                        || prior.ruleChangeId() < 1 || prior.maxDaysAhead() < 1 || prior.maxDaysAhead() > 30
                        || prior.applicationVersion() == null || !UUID.fromString(prior.batchId()).toString().equals(prior.batchId()))) {
                    return false;
                }
            }
            return true;
        }

        RegressionBatch render(Map<String, RegressionRun> runs, Status status, Instant completedAt, String reason) {
            int passed = 0, failed = 0, blocked = 0, skipped = 0;
            boolean stopped = false;
            var items = new java.util.ArrayList<Item>();
            for (var target : targets) {
                var selected = target.selection();
                var run = runs.get(target.runId());
                var outcome = run == null ? Outcome.SKIPPED : Outcome.valueOf(run.status().name());
                if (run != null && (stopped || run.projectId() != projectId || run.taskId() != selected.taskId()
                        || !run.check().equals(selected.check()) || run.failedAttempt() != selected.failedAttempt()
                        || run.attempt() != selected.attempts() + 1 || run.ruleChangeId() != ruleChangeId
                        || run.maxDaysAhead() != maxDaysAhead || run.integrationVersion() != integrationVersion
                        || !run.applicationVersion().equals(applicationVersion))) {
                    throw invalid();
                }
                switch (outcome) {
                    case PASSED -> passed++;
                    case FAILED -> failed++;
                    case BLOCKED -> blocked++;
                    case SKIPPED -> {
                        stopped = true;
                        skipped++;
                    }
                    case RUNNING -> {
                        if (status != Status.RUNNING) {
                            throw invalid();
                        }
                        stopped = true;
                    }
                }
                items.add(new Item(selected.taskId(), selected.check(), selected.failedAttempt(), selected.attempts(),
                        target.runId(), outcome, run, target.previous()));
            }
            if (items.size() - skipped != runs.size() || status == Status.COMPLETED && skipped != 0) {
                throw invalid();
            }
            return new RegressionBatch(projectId, batchId, attempt, ruleChangeId, maxDaysAhead, integrationVersion,
                    applicationVersion, startedAt, completedAt, status, reason, passed, failed, blocked, skipped,
                    List.copyOf(items));
        }
    }

    static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    static ApiException invalid() {
        return new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "REGRESSION_BATCH_INVALID", "回归批次记录不完整或与练习回执不一致");
    }
}
