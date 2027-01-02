package com.devarena.clienttask;

import java.util.List;

import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Status;
import com.devarena.acceptance.StudyRoomPlan;
import com.devarena.clienttask.DeliveryInspection.Step;
import com.devarena.clienttask.DeliveryReceipt.Inspection;
import com.devarena.integration.service.StudyRoomService;

import static com.devarena.clienttask.DeliveryInspection.Step.LAST_CREATE;
import static com.devarena.clienttask.DeliveryInspection.Step.LAST_QUERY;
import static com.devarena.clienttask.DeliveryInspection.Step.LAST_REPLAY;
import static com.devarena.clienttask.DeliveryInspection.Step.OUTSIDE_CREATE;

/** 每次只复测一个返工项。复用试订与清理逻辑，不占用交付报告，不生成甲方结论。 */
final class RegressionInspection {

    private RegressionInspection() {
    }

    static Inspection execute(StudyRoomService rooms, long projectId, int integrationVersion, String exerciseRunId,
                              StudyRoomPlan plan, String checkId, String existingOrder) {
        var steps = steps(checkId);
        String identity = "practice-" + exerciseRunId;
        return new DeliveryInspection(rooms, projectId, integrationVersion, plan.lastDay(), plan.beyondWindow(),
                identity, identity).execute(steps, steps.isEmpty() ? existingOrder : null);
    }

    static List<Step> steps(String checkId) {
        if ("OLD_ORDER".equals(checkId)) {
            return List.of();
        }
        var target = Step.valueOf(checkId);
        return switch (target) {
            case LAST_QUERY, OUTSIDE_QUERY -> List.of(target);
            case LAST_CREATE, OUTSIDE_CREATE -> List.of(LAST_QUERY, target);
            case LAST_REPLAY -> List.of(LAST_QUERY, LAST_CREATE, target);
            // 重放和超限新单均可能意外修改首单，回查前须重现两次操作。
            case CHECK_SAVED -> List.of(LAST_QUERY, LAST_CREATE, LAST_REPLAY, OUTSIDE_CREATE, target);
        };
    }

    /** 前置条件失败不代表本题失败。没有实际执行目标，或不能确认清理时，都只能待核实。 */
    static Status verdict(String checkId, Inspection inspection) {
        var steps = steps(checkId);
        var cleanup = inspection.cleanup().status();
        var checks = inspection.checks();
        if (cleanup == CleanupStatus.REVIEW_REQUIRED || checks.size() != steps.size()) {
            return Status.BLOCKED;
        }
        if (steps.isEmpty()) {
            return switch (inspection.existingOrder()) {
                case "PASSED" -> Status.PASSED;
                case "FAILED" -> Status.FAILED;
                case null, default -> Status.BLOCKED;
            };
        }
        for (int i = 0; i < steps.size(); i++) {
            var check = checks.get(i);
            if (!steps.get(i).name().equals(check.id()) || i < steps.size() - 1 && check.status() != Status.PASSED) {
                return Status.BLOCKED;
            }
        }
        return switch (checks.getLast().status()) {
            case FAILED -> Status.FAILED;
            case BLOCKED, SKIPPED -> Status.BLOCKED;
            case PASSED -> switch (steps.getLast()) {
                case LAST_CREATE, LAST_REPLAY, CHECK_SAVED -> cleanup == CleanupStatus.VERIFIED
                        ? Status.PASSED : Status.BLOCKED;
                case LAST_QUERY, OUTSIDE_QUERY, OUTSIDE_CREATE -> Status.PASSED;
            };
        };
    }
}
