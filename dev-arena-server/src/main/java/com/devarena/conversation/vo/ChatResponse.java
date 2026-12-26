package com.devarena.conversation.vo;

import com.devarena.conversation.model.ChatSession;

public record ChatResponse(String sessionId, String scenarioId, String content) {

    public ChatResponse(ChatSession session, String content) {
        this(session.sessionId(), session.scenarioId(), content);
    }
}
