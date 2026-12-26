package com.devarena;

import com.devarena.agent.client.ClientAgent;
import com.devarena.agent.requirement.RequirementAnalystAgent;
import com.devarena.execution.model.AgentActivity;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionTrace;

/** 直接调用服务或 Agent 的测试也使用独立的执行上下文。 */
public final class TestExecutions {

    private TestExecutions() {
    }

    public static ExecutionTrace trace(Operation operation) {
        return new ExecutionTrace(operation, "test");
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
