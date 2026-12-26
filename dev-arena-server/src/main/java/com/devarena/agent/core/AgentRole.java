package com.devarena.agent.core;

import java.util.List;
import java.util.Objects;

import org.springframework.util.Assert;

/** 注册时保留 Java 类型，外部只能读取公开的角色说明。 */
public record AgentRole<A extends Agent<?, ?>>(Class<A> type, Info info) {

    public AgentRole {
        Objects.requireNonNull(type);
        Objects.requireNonNull(info);
    }

    public record Info(String id, String name, String objective, List<String> capabilities) {
        public Info {
            Assert.isTrue(id != null && id.matches("[a-z][a-z0-9-]{0,63}"), "Agent ID 格式不正确");
            Assert.hasText(name, "Agent 名称不能为空");
            Assert.hasText(objective, "Agent 职责不能为空");
            capabilities = List.copyOf(capabilities);
            Assert.notEmpty(capabilities, "Agent 至少需要一种能力");
            capabilities.forEach(value -> Assert.hasText(value, "Agent 能力不能为空"));
        }
    }
}
