package com.devarena.conversation.dto;

import java.util.UUID;

import com.devarena.scenario.model.Scenario;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ChatRequest(
        @Pattern(regexp = "[a-zA-Z0-9_-]{1,64}", message = "会话 ID 只能包含 1 到 64 个英文字母、数字、下划线或短横线")
        String sessionId,

        @Pattern(regexp = Scenario.ID_PATTERN, message = "场景 ID 格式不正确")
        String scenarioId,

        @NotBlank(message = "消息不能为空")
        @Size(max = 4000, message = "消息长度不能超过 4000 个字符")
        String message
) {
    public ChatRequest {
        if (sessionId == null) {
            sessionId = UUID.randomUUID().toString();
        }
    }
}
