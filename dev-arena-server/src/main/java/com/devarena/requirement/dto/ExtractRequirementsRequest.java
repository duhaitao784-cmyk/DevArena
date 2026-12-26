package com.devarena.requirement.dto;

import com.devarena.conversation.dto.ChatRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record ExtractRequirementsRequest(
        @NotBlank(message = "请选择要提取需求的会话")
        @Pattern(regexp = ChatRequest.SESSION_ID_PATTERN, message = "会话 ID 格式不正确")
        String sessionId
) {
}
