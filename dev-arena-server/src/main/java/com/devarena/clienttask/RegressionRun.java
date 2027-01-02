package com.devarena.clienttask;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;

import com.devarena.acceptance.AcceptanceReport;
import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceInputs;
import com.devarena.clienttask.DeliveryReceipt.Inspection;

/** 独立的专项回执。练习编号不引用平台验收报告，也不能用来交付。 */
public record RegressionRun(long projectId, long taskId, String check, String runId, int attempt, int failedAttempt,
                            int integrationVersion, String applicationVersion, int maxDaysAhead, long ruleChangeId,
                            Instant startedAt, Instant completedAt, Status status, String reason, Inspection inspection) {

    public enum Status { RUNNING, PASSED, FAILED, BLOCKED }

    static RegressionRun start(long projectId, RegressionNotebook.Item item, RegressionService.Request input,
                               AcceptanceInputs.Snapshot snapshot) {
        var rule = snapshot.plan().rule();
        return new RegressionRun(projectId, item.taskId(), item.check(), input.runId(), item.attempts() + 1,
                item.failed().attempt(), input.integrationVersion(), snapshot.manifest().applicationVersion(),
                rule.maxDaysAhead(), rule.ruleChangeId(), now(), null, Status.RUNNING, null, null);
    }

    RegressionRun finish(Inspection evidence) {
        var result = RegressionInspection.verdict(check, evidence);
        return switch (result) {
            case PASSED -> complete(Status.PASSED, null, evidence);
            case FAILED -> complete(Status.FAILED, null, evidence);
            case BLOCKED, SKIPPED -> {
                String message = "本题未得到业务结论，请核对前置检查、空位和接入状态。";
                if (evidence.cleanup().status() == CleanupStatus.REVIEW_REQUIRED) {
                    message = "试订清理未确认，请先按回执核对预约和座位状态。";
                } else if ("OLD_ORDER".equals(check)) {
                    message = "缺少符合现行规则的旧单样本或样本自测出错，请核对应用上限、补充自测并重新检查连接。";
                }
                yield complete(Status.BLOCKED, message, evidence);
            }
        };
    }

    RegressionRun interrupted() {
        String message = "练习中断，未自动重试。";
        if (RegressionInspection.steps(check).size() > 1) {
            message += "请先核实 practice-" + runId + " 的试订与清理情况。";
        }
        return complete(Status.BLOCKED, message, null);
    }

    RegressionRun stale() {
        return complete(Status.BLOCKED, "项目、规则或接入已变化，请先核对清理结果，再刷新错题本。", inspection);
    }

    private RegressionRun complete(Status result, String message, Inspection evidence) {
        return new RegressionRun(projectId, taskId, check, runId, attempt, failedAttempt, integrationVersion,
                applicationVersion, maxDaysAhead, ruleChangeId, startedAt, now(), result, message, evidence);
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    boolean consistent(RegressionMapper.Stored row) {
        if (projectId != row.projectId() || taskId != row.taskId() || !row.checkId().equals(check)
                || attempt != row.attempt() || failedAttempt != row.failedAttempt() || !row.runId().equals(runId)
                || status != row.status() || startedAt == null || integrationVersion <= 0 || applicationVersion == null
                || maxDaysAhead < 1 || maxDaysAhead > 30 || ruleChangeId <= 0) {
            return false;
        }
        var steps = RegressionInspection.steps(check);
        if (status == Status.RUNNING) {
            return completedAt == null && inspection == null && reason == null;
        }
        if (completedAt == null || (status == Status.BLOCKED) != (reason != null)) {
            return false;
        }
        if (inspection == null) {
            return status == Status.BLOCKED;
        }
        if (inspection.cleanup() == null || inspection.cleanup().status() == null
                || steps.size() != inspection.checks().size()
                || inspection.existingOrder() != null && (!steps.isEmpty()
                    || !Set.of("PASSED", "FAILED", "ERROR").contains(inspection.existingOrder()))) {
            return false;
        }
        boolean stopped = false;
        for (int i = 0; i < steps.size(); i++) {
            var step = inspection.checks().get(i);
            if (!steps.get(i).name().equals(step.id()) || step.slot() == null || step.status() == null
                    || stopped != (step.status() == AcceptanceReport.Status.SKIPPED)) {
                return false;
            }
            stopped = step.status() != AcceptanceReport.Status.PASSED;
        }
        return status == Status.BLOCKED || status.name().equals(RegressionInspection.verdict(check, inspection).name());
    }
}
