package com.devarena.agent.core;

import com.devarena.execution.model.AgentActivity;

/** 各角色自行定义输入和结果类型，避免在通用参数表里混入其他角色的私有信息。 */
public interface Agent<C, R> {

    AgentRole<?> role();

    R execute(C context, AgentActivity activity);
}
