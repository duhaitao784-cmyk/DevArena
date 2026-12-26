package com.devarena.evaluation;

import java.util.List;
import java.util.concurrent.TimeUnit;

import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionDetail.Status;
import com.devarena.execution.model.ExecutionLimits;

/** 仅返回用例标识、检查结果和实际用量，不携带对话、判分词表、工具参数或异常正文。 */
public record EvaluationReport(String suiteVersion, String provider, int total, int passed, int failed,
                               double passRate, long durationMs, int modelCalls, int toolCalls,
                               int reportedCalls, Long totalTokens, List<Result> results) {

    public record Result(String id, String title, String scenarioId, Operation operation,
                         boolean passed, Status status, String errorCode, long durationMs,
                         int modelCalls, List<String> tools, int reportedCalls, Long totalTokens,
                         ExecutionLimits limits, List<Check> checks) {
    }

    public record Check(String code, boolean passed, String detail) {
    }

    static EvaluationReport summarize(String version, String provider, long start, List<Result> results) {
        int passed = 0, models = 0, tools = 0, reported = 0;
        long tokens = 0;
        for (var result : results) {
            if (result.passed()) {
                passed++;
            }
            models += result.modelCalls();
            tools += result.tools().size();
            reported += result.reportedCalls();
            if (result.totalTokens() != null) {
                tokens += result.totalTokens();
            }
        }
        int total = results.size();
        double rate = Math.round(passed * 10000.0 / total) / 100.0;
        return new EvaluationReport(version, provider, total, passed, total - passed, rate,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), models, tools, reported,
                reported == 0 ? null : tokens, List.copyOf(results));
    }
}
