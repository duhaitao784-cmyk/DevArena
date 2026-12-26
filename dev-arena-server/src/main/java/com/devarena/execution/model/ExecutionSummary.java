package com.devarena.execution.model;

import java.util.List;

import com.devarena.execution.model.ExecutionDetail.Info;

/** 按筛选范围汇总。未上报用量的调用只计次数，不推算 Token。 */
public record ExecutionSummary(long executionCount, long succeededCount, long failedCount, long partialCount,
                               long skippedCount, long cancelledCount, long durationMs, long modelCalls,
                               long toolCalls, long reportedCalls, Long inputTokens, Long outputTokens,
                               Long totalTokens) {

    public static ExecutionSummary from(List<Info> entries) {
        long succeeded = 0, failed = 0, partial = 0, skipped = 0, cancelled = 0;
        long duration = 0, models = 0, tools = 0, reported = 0, input = 0, output = 0, total = 0;
        for (var item : entries) {
            switch (item.status()) {
                case SUCCEEDED -> succeeded++;
                case FAILED -> failed++;
                case PARTIAL -> partial++;
                case SKIPPED -> skipped++;
                case CANCELLED -> cancelled++;
            }
            duration += item.durationMs();
            models += item.modelCalls();
            tools += item.toolCalls();
            reported += item.reportedCalls();
            if (item.reportedCalls() > 0) {
                input += item.inputTokens();
                output += item.outputTokens();
                total += item.totalTokens();
            }
        }
        return new ExecutionSummary(entries.size(), succeeded, failed, partial, skipped, cancelled,
                duration, models, tools, reported, reported == 0 ? null : input,
                reported == 0 ? null : output, reported == 0 ? null : total);
    }
}
