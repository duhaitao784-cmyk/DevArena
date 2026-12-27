package com.devarena.conversation.dto;

import java.util.UUID;

import com.devarena.scenario.model.Scenario;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

public record ChatRequest(
        @NotNull(message = "启用首轮保护时必须提供固定的 sessionId")
        @Pattern(regexp = ChatRequest.SESSION_ID_PATTERN, message = "会话 ID 只能包含 1 到 64 个英文字母、数字、下划线或短横线")
        String sessionId,

        @Positive(message = "项目 ID 必须为正整数")
        Long projectId,

        @Size(max = 255, message = "场景 ID 过长")
        @Pattern(regexp = Scenario.ID_PATTERN, message = "场景 ID 格式不正确")
        String scenarioId,

        @NotBlank(message = "消息不能为空")
        @Size(max = 4000, message = "消息长度不能超过 4000 个字符")
        String message,

        boolean firstTurnOnly
) {
    public static final String SESSION_ID_PATTERN = "[a-zA-Z0-9_-]{1,64}";

    public ChatRequest {
        // 首轮重试需要客户端事先持有同一个 ID。普通聊天保留自动创建会话的行为。
        if (sessionId == null && !firstTurnOnly) {
            sessionId = UUID.randomUUID().toString();
        }
    }

    // 省略时兼容已有客户端。显式传 null、数字或字符串时，不能默默关闭首轮保护。
    @JsonCreator
    static ChatRequest fromJson(@JsonProperty("sessionId") String sessionId,
                                @JsonProperty("projectId") Long projectId,
                                @JsonProperty("scenarioId") String scenarioId,
                                @JsonProperty("message") String message,
                                @JsonProperty("firstTurnOnly") JsonNode firstTurnOnly) {
        if (firstTurnOnly != null && !firstTurnOnly.isBoolean()) {
            throw new IllegalArgumentException("firstTurnOnly 必须是布尔值");
        }
        return new ChatRequest(sessionId, projectId, scenarioId, message,
                firstTurnOnly != null && firstTurnOnly.booleanValue());
    }

    @JsonAnySetter
    void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("聊天请求包含未知字段");
    }
}
