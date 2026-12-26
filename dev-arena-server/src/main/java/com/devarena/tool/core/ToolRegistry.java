package com.devarena.tool.core;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.devarena.agent.core.AgentRole;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Component;

/** 仅向所属角色提供显式注册的工具。工具说明和实际回调来自同一组 @Tool 方法。 */
@Component
public class ToolRegistry {

    public interface ToolSet {
        AgentRole<?> role();
    }

    public record Info(String name, String description) {
    }

    private final Map<AgentRole<?>, List<ToolCallback>> byRole = new HashMap<>();

    public ToolRegistry(List<ToolSet> sets) {
        var grouped = new HashMap<AgentRole<?>, Map<String, ToolCallback>>();
        for (var set : sets) {
            var tools = grouped.computeIfAbsent(set.role(), ignored -> new TreeMap<>());
            for (var callback : ToolCallbacks.from(set)) {
                String name = callback.getToolDefinition().name();
                if (tools.putIfAbsent(name, callback) != null) {
                    throw new IllegalStateException("同一角色的工具名重复 " + name);
                }
            }
        }
        grouped.forEach((role, tools) -> byRole.put(role, List.copyOf(tools.values())));
    }

    public List<ToolCallback> callbacks(AgentRole<?> role) {
        return byRole.getOrDefault(role, List.of());
    }

    public List<Info> describe(AgentRole<?> role) {
        return callbacks(role).stream().map(ToolCallback::getToolDefinition)
                .map(definition -> new Info(definition.name(), definition.description())).toList();
    }
}
