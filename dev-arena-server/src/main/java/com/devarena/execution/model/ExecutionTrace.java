package com.devarena.execution.model;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.devarena.agent.core.AgentRole;
import com.devarena.conversation.model.ChatSession;
import com.devarena.execution.model.ExecutionDetail.Info;
import com.devarena.execution.model.ExecutionDetail.Kind;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionDetail.Status;
import com.devarena.execution.model.ExecutionDetail.Step;

/** 一次入口请求生成一条执行记录。联合采访按顺序产生两个独立的角色步骤。 */
public final class ExecutionTrace {

    private final String id = UUID.randomUUID().toString();
    private final Instant startedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    private final long started = System.nanoTime();
    private final Operation operation;
    private final String provider;
    private final ExecutionBudget budget;
    private final List<Step> steps = new ArrayList<>();
    private Long projectId;
    private Long conversationId;
    private String sessionId;
    private AgentActivity current;
    private String analysisError;

    public ExecutionTrace(Operation operation, String provider, ExecutionLimits limits) {
        this.operation = operation;
        this.provider = provider;
        this.budget = new ExecutionBudget(limits, started);
    }

    public String id() {
        return id;
    }

    public Long conversationId() {
        return conversationId;
    }

    public boolean bound() {
        return projectId != null || sessionId != null;
    }

    public void bind(ChatSession session) {
        bind(session.projectId(), session.conversationId(), session.sessionId());
    }

    public void bind(Long projectId, Long conversationId, String sessionId) {
        this.projectId = projectId;
        this.conversationId = conversationId;
        this.sessionId = sessionId;
    }

    public AgentActivity begin(AgentRole<?> role, Operation action) {
        if (current != null) {
            steps.add(current.finish(Status.SUCCEEDED, null));
        }
        current = new AgentActivity(role.info().id(), action, provider, budget);
        return current;
    }

    public void analysisFailed(String code) {
        analysisError = code;
    }

    public ExecutionDetail finish(Status status, String errorCode) {
        if (analysisError != null) {
            status = Status.PARTIAL;
            errorCode = analysisError;
        }
        if (current != null) {
            steps.add(current.finish(status == Status.PARTIAL ? Status.FAILED : status, errorCode));
            current = null;
        }
        if (status == Status.SUCCEEDED && !steps.isEmpty() && steps.stream().allMatch(s -> s.status() == Status.SKIPPED)) {
            status = Status.SKIPPED;
        }
        int models = 0, tools = 0, reported = 0;
        long input = 0, output = 0, total = 0;
        for (var step : steps) {
            for (var call : step.calls()) {
                if (call.type() == Kind.TOOL) {
                    tools++;
                    continue;
                }
                models++;
                var usage = call.usage();
                if (usage != null) {
                    reported++;
                    input += usage.inputTokens();
                    output += usage.outputTokens();
                    total += usage.totalTokens();
                }
            }
        }
        var info = new Info(id, projectId, sessionId, operation, status, errorCode, startedAt,
                AgentActivity.elapsed(started), models, tools, reported,
                reported == 0 ? null : input, reported == 0 ? null : output, reported == 0 ? null : total);
        return new ExecutionDetail(info, List.copyOf(steps), budget.limits());
    }
}
