package com.devarena.clienttask;

import java.time.Instant;
import java.time.ZoneOffset;

import com.devarena.requirement.entity.RequirementChangeRequest.Status;

/** 进度来自实际会话、审批、覆盖和验收。仅来信和交付结果是不可变的业务事实。 */
public record ClientTask(long id, long projectId, String kind, String title, String message, long baseChangeId,
                         int fromDays, int toDays, String baselineRunId, Instant createdAt,
                         String sessionId, boolean hasReply, Long requestId, Status requestStatus, Long requirementId,
                         Stage stage, String deliveryRunId, Instant deliveredAt, DeliveryReceipt lastDelivery) {

    public enum Stage {
        RECEIVED, CLARIFIED, PENDING, REJECTED, MAPPING, RETEST, READY, REVIEWING, REWORK, BLOCKED, DELIVERED, SUPERSEDED
    }

    static ClientTask from(ClientTaskMapper.Row row, Stage stage, String runId, DeliveryReceipt lastDelivery) {
        return new ClientTask(row.id(), row.projectId(), row.kind(), row.title(), row.message(), row.baseChangeId(),
                row.fromDays(), row.toDays(), row.baselineRunId(), row.createdAt().toInstant(ZoneOffset.UTC),
                row.sessionId(), row.hasReply(), row.requestId(), row.requestStatus(), row.requirementId(), stage,
                runId, row.deliveredAt() == null ? null : row.deliveredAt().toInstant(ZoneOffset.UTC), lastDelivery);
    }
}
