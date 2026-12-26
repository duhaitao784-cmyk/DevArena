package com.devarena.conversation.dto;

import jakarta.validation.constraints.Size;

public record CreateConversationRequest(
        @Size(max = 160, message = "会话标题不能超过 160 个字符")
        String title
) {
}
