package com.devarena.clienttask;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

import com.devarena.acceptance.AcceptanceReport;
import com.devarena.acceptance.AcceptanceReport.Check;
import com.devarena.acceptance.AcceptanceReport.Cleanup;
import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.acceptance.StudyRoomPlan;

/** 一次交付对应一份已保存的平台报告。历史不随接入、审批、模型或应用的变化重新计算。 */
public record DeliveryReceipt(long projectId, long taskId, int attempt, String runId, long requestId,
                              int integrationVersion, String applicationVersion, int fromDays, int toDays,
                              Slot lastDay, Slot outside, Instant startedAt, Instant completedAt,
                              Status status, Inspection inspection, DeliveryFeedback feedback) {

    public enum Status { REVIEWING, PASSED, REWORK, BLOCKED }

    public record Inspection(List<Check> checks, Cleanup cleanup, String existingOrder) {
        public Inspection {
            checks = List.copyOf(checks);
        }

        Status verdict() {
            if (cleanup.status() == CleanupStatus.REVIEW_REQUIRED
                    || checks.stream().anyMatch(c -> c.status() == AcceptanceReport.Status.BLOCKED)) {
                return Status.BLOCKED;
            }
            if (checks.stream().anyMatch(c -> c.status() == AcceptanceReport.Status.FAILED)
                    || "FAILED".equals(existingOrder)) {
                return Status.REWORK;
            }
            if ("ERROR".equals(existingOrder) || cleanup.status() != CleanupStatus.VERIFIED
                    || checks.size() != DeliveryInspection.Step.values().length
                    || checks.stream().anyMatch(c -> c.status() != AcceptanceReport.Status.PASSED)) {
                return Status.BLOCKED;
            }
            return Status.PASSED;
        }
    }

    static DeliveryReceipt start(ClientTaskMapper.Row task, int attempt, AcceptanceReport report, StudyRoomPlan plan) {
        return new DeliveryReceipt(task.projectId(), task.id(), attempt, report.runId(), task.requestId(),
                report.integrationVersion(), report.applicationVersion(), task.fromDays(), task.toDays(),
                plan.lastDay(), plan.beyondWindow(), now(), null, Status.REVIEWING, null, null);
    }

    DeliveryReceipt finish(Inspection evidence, DeliveryFeedback response) {
        return completed(evidence.verdict(), evidence, response);
    }

    DeliveryReceipt blocked(DeliveryFeedback response) {
        return completed(Status.BLOCKED, inspection, response);
    }

    /** 读取历史只校验本轮内部的证据关系，不用当前项目或新文案重算旧反馈。 */
    boolean consistent() {
        if (startedAt == null || lastDay == null || outside == null || requestId <= 0 || integrationVersion <= 0
                || applicationVersion == null || fromDays < 1 || fromDays > 30 || toDays < 1 || toDays > 30
                || fromDays == toDays) {
            return false;
        }
        if (status == Status.REVIEWING) {
            return completedAt == null && feedback == null && inspection == null;
        }
        if (completedAt == null || feedback == null || feedback.source() == null || feedback.focus() == null
                || feedback.message() == null || feedback.nextStep() == null) {
            return false;
        }
        if (inspection == null) {
            return status == Status.BLOCKED && "INTERRUPTED".equals(feedback.focus());
        }
        var steps = DeliveryInspection.Step.values();
        if (inspection.cleanup() == null || inspection.cleanup().status() == null || inspection.checks().size() != steps.length
                || inspection.existingOrder() != null && !Set.of("PASSED", "FAILED", "ERROR").contains(inspection.existingOrder())) {
            return false;
        }
        boolean stopped = false;
        for (int i = 0; i < steps.length; i++) {
            var check = inspection.checks().get(i);
            if (check.status() == null || !steps[i].name().equals(check.id()) || !steps[i].slot(this).equals(check.slot())
                    || stopped != (check.status() == AcceptanceReport.Status.SKIPPED)) {
                return false;
            }
            stopped = check.status() != AcceptanceReport.Status.PASSED;
        }
        if ("STALE".equals(feedback.focus())) {
            return status == Status.BLOCKED;
        }
        return !"INTERRUPTED".equals(feedback.focus()) && status == inspection.verdict()
                && (status == Status.PASSED) == "ACCEPTED".equals(feedback.focus());
    }

    private DeliveryReceipt completed(Status result, Inspection evidence, DeliveryFeedback response) {
        return new DeliveryReceipt(projectId, taskId, attempt, runId, requestId, integrationVersion, applicationVersion,
                fromDays, toDays, lastDay, outside, startedAt, now(), result, evidence, response);
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
