package com.devarena.execution.model;

import com.devarena.conversation.dto.ChatRequest;
import com.devarena.execution.model.ExecutionDetail.Info;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionDetail.Status;
import jakarta.validation.constraints.Pattern;

public record ExecutionFilter(Operation operation, Status status,
                              @Pattern(regexp = ChatRequest.SESSION_ID_PATTERN, message = "会话 ID 格式不正确")
                              String sessionId) {

    public boolean matches(Info info) {
        return (operation == null || operation == info.operation())
                && (status == null || status == info.status())
                && (sessionId == null || sessionId.equals(info.sessionId()));
    }
}
