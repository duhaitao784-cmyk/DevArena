package com.devarena.orchestration;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.devarena.agent.core.Agent;
import com.devarena.agent.core.AgentRole;
import com.devarena.common.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** 只注册当前 Profile 下的实现。角色 ID 重复或声明类型不匹配时，直接拒绝启动。 */
@Component
public class AgentRegistry {

    private final Map<String, Agent<?, ?>> agents;

    public AgentRegistry(List<Agent<?, ?>> implementations) {
        var registered = new TreeMap<String, Agent<?, ?>>();
        for (var agent : implementations) {
            var role = agent.role();
            String id = role.info().id();
            if (!role.type().isInstance(agent)) {
                throw new IllegalStateException("Agent 声明类型与实现不符 " + id);
            }
            if (registered.putIfAbsent(id, agent) != null) {
                throw new IllegalStateException("重复的 Agent ID " + id);
            }
        }
        agents = Collections.unmodifiableMap(registered);
    }

    public List<AgentRole.Info> list() {
        return agents.values().stream().map(agent -> agent.role().info()).toList();
    }

    public AgentRole.Info describe(String id) {
        return role(id).info();
    }

    public AgentRole<?> role(String id) {
        var agent = agents.get(id);
        if (agent == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "AGENT_NOT_FOUND", "当前环境没有启用该智能体");
        }
        return agent.role();
    }

    /** 业务服务按预先声明的角色取得实现，调用方不能通过 HTTP 指定任意执行目标。 */
    public <A extends Agent<?, ?>> A require(AgentRole<A> role) {
        var agent = agents.get(role.info().id());
        if (agent == null || !role.equals(agent.role())) {
            throw new IllegalStateException("缺少匹配的 Agent " + role.info().id());
        }
        return role.type().cast(agent);
    }
}
