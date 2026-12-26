package com.devarena.conversation.vo;

import com.devarena.conversation.model.ChatSession;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatResponse(String sessionId, String scenarioId, String content, Long projectId) {

    public ChatResponse(ChatSession session, String content) {
        this(session.sessionId(), session.scenarioId(), content, session.projectId());
    }
}
