package com.devarena.review;

import java.time.Instant;
import java.util.List;

import com.devarena.review.ProjectEventMapper.Row;
import com.fasterxml.jackson.annotation.JsonInclude;

/** source 为同一项目内可直接 GET 的原始记录。每个事件只附带定位与核对所需的字段。 */
public record ProjectEvent(String eventId, Type type, Instant occurredAt, String title, String status,
                           String source, Details details) {

    public enum Type {
        PROJECT_CREATED, AGENT_EXECUTION, INTERVIEW_TURN, REQUIREMENT_VERSION,
        CHANGE_REQUESTED, CHANGE_DECIDED, ACCEPTANCE_RUN, INCIDENT_RUN, CLIENT_TASK, CLIENT_DELIVERY
    }

    public record Page(long projectId, List<ProjectEvent> events, String nextAfter) {
    }

    public sealed interface Details {
    }

    public record Execution(String executionId, String operation,
                            @JsonInclude(JsonInclude.Include.NON_NULL) String reportSource) implements Details {
    }

    public record Turn(String sessionId, long questionSequence, long answerSequence, long answerMessageId) implements Details {
    }

    public record Version(long requirementId, int version, String changeType, Long changeRequestId,
                          Long originalMessageId) implements Details {
    }

    public record Change(long changeRequestId, long requirementId, int requirementVersion,
                         Long sourceMessageId) implements Details {
    }

    public record Acceptance(String runId, int integrationVersion, String cleanupStatus) implements Details {
    }

    public record Incident(String runId, int integrationVersion, String cleanupStatus, String incidentId,
                           String acceptanceRunId) implements Details {
    }

    public record Letter(long taskId, String baselineRunId) implements Details {
    }

    public record Delivery(long taskId, Integer attempt, String runId) implements Details {
    }

    static String messages(long projectId, String sessionId, long answerSequence) {
        return "/api/v1/projects/" + projectId + "/conversations/" + sessionId
                + "/messages?after=" + (answerSequence - 2) + "&limit=2";
    }

    static ProjectEvent from(long projectId, Row row) {
        var base = "/api/v1/projects/" + projectId;
        var ref = row.reference();
        var id = row.eventType().name() + "-" + row.sourceId();
        return switch (row.eventType()) {
            case PROJECT_CREATED -> new ProjectEvent(id, row.eventType(), row.occurredAt(),
                    "创建训练项目", null, base, null);
            case AGENT_EXECUTION -> new ProjectEvent(id, row.eventType(), row.occurredAt(),
                    "执行 Agent 任务 " + row.action(), row.outcome(), base + "/executions/" + ref,
                    new Execution(ref, row.action(),
                            row.reportId() == null ? null : ProjectReport.path(projectId, row.reportId())));
            case INTERVIEW_TURN -> new ProjectEvent(id, row.eventType(), row.occurredAt(),
                    "保存第 " + row.sequenceNo() / 2 + " 轮甲方问答", null,
                    messages(projectId, ref, row.sequenceNo()),
                    new Turn(ref, row.sequenceNo() - 1, row.sequenceNo(), row.sourceMessageId()));
            case REQUIREMENT_VERSION -> new ProjectEvent(id, row.eventType(), row.occurredAt(),
                    "需求 #" + row.requirementId() + " 形成第 " + row.version() + " 版", row.outcome(),
                    base + "/requirements/" + row.requirementId() + "/changes/" + row.version(),
                    new Version(row.requirementId(), row.version(), row.action(),
                            ref == null ? null : Long.valueOf(ref), row.sourceMessageId()));
            case CHANGE_REQUESTED, CHANGE_DECIDED -> new ProjectEvent(id, row.eventType(), row.occurredAt(),
                    (row.eventType() == Type.CHANGE_REQUESTED ? "提交" : "处理") + "变更申请 #" + row.sourceId(),
                    row.outcome(), base + "/change-requests/" + row.sourceId(),
                    new Change(row.sourceId(), row.requirementId(), row.version(), row.sourceMessageId()));
            case ACCEPTANCE_RUN -> new ProjectEvent(id, row.eventType(), row.occurredAt(),
                    "执行自动验收", row.outcome(), base + "/acceptance/runs/" + ref,
                    new Acceptance(ref, row.version(), row.cleanupStatus()));
            case INCIDENT_RUN -> new ProjectEvent(id, row.eventType(), row.occurredAt(),
                    "执行故障演练 " + row.action(), row.outcome(), base + "/incidents/runs/" + ref,
                    new Incident(ref, row.version(), row.cleanupStatus(), row.action(), row.acceptanceRunId()));
            case CLIENT_TASK -> new ProjectEvent(id, row.eventType(), row.occurredAt(),
                    "收到王经理来信 · " + row.action(), null, base + "/client-tasks", new Letter(row.sourceId(), ref));
            case CLIENT_DELIVERY -> {
                long taskId = row.sequenceNo();
                var attempt = row.version();
                String path = attempt == null ? "" : "/" + taskId + "/deliveries/" + attempt;
                yield new ProjectEvent(id, row.eventType(), row.occurredAt(),
                        row.action() + (attempt == null ? " · 旧版交付" : " · 第 " + attempt + " 次交付"),
                        row.outcome(), base + "/client-tasks" + path, new Delivery(taskId, attempt, ref));
            }
        };
    }
}
