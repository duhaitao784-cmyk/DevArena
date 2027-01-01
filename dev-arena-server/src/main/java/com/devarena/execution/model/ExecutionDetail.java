package com.devarena.execution.model;

import java.time.Instant;
import java.util.List;

/** 只允许写入运行指标、受控名称与错误码，不持有模型消息、工具参数或异常对象。 */
public record ExecutionDetail(Info execution, List<Step> steps, ExecutionLimits limits) {

    public enum Operation {
        CHAT, STREAM_CHAT, INTERVIEW, EXTRACT_REQUIREMENTS, ASK_REQUIREMENTS, REVIEW_PROJECT, REVIEW_DELIVERY
    }

    public enum Status { SUCCEEDED, FAILED, PARTIAL, SKIPPED, CANCELLED }

    public enum Kind { MODEL, TOOL }

    public record Info(String executionId, Long projectId, String sessionId, Operation operation,
                       Status status, String errorCode, Instant startedAt, long durationMs,
                       int modelCalls, int toolCalls, int reportedCalls,
                       Long inputTokens, Long outputTokens, Long totalTokens) {
    }

    public record Step(String agentId, Operation operation, Status status, String errorCode,
                       long durationMs, List<Call> calls) {
    }

    public record Call(Kind type, String name, Status status, String errorCode, long durationMs, Tokens usage) {
    }

    public record Tokens(long inputTokens, long outputTokens, long totalTokens) {
    }
}
