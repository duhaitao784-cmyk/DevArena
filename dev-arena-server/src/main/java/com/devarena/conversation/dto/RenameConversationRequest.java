package com.devarena.conversation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RenameConversationRequest(
        @NotBlank(message = "会话标题不能为空白")
        @Size(max = 160, message = "会话标题不能超过 160 个字符")
        String title
) {
}
