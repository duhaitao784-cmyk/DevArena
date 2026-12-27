package com.devarena;

import java.util.List;

import com.devarena.agent.client.ClientAgent;
import com.devarena.agent.requirement.RequirementAnalystAgent;
import com.devarena.execution.model.AgentActivity;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionLimits;
import com.devarena.execution.model.ExecutionTrace;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

/** 直接调用服务或 Agent 的测试也使用独立的执行上下文。 */
public final class TestExecutions {

    public static final ExecutionLimits LIMITS = new ExecutionLimits(5, 4, 32768, 4096, 90000);

    private TestExecutions() {
    }

    public static ExecutionTrace trace(Operation operation) {
        return new ExecutionTrace(operation, "test", LIMITS);
    }

    public static ChatResponse streamEnd(String reason) {
        var metadata = ChatGenerationMetadata.builder().finishReason(reason).build();
        return new ChatResponse(List.of(new Generation(new AssistantMessage(""), metadata)));
    }

    public static AgentActivity client() {
        return trace(Operation.CHAT).begin(ClientAgent.ROLE, Operation.CHAT);
    }

    public static AgentActivity analyst() {
        return trace(Operation.EXTRACT_REQUIREMENTS).begin(RequirementAnalystAgent.ROLE, Operation.EXTRACT_REQUIREMENTS);
    }

    public static AgentActivity question() {
        return trace(Operation.ASK_REQUIREMENTS).begin(RequirementAnalystAgent.ROLE, Operation.ASK_REQUIREMENTS);
    }
}
