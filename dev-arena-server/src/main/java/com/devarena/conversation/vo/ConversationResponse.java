package com.devarena.conversation.vo;

import java.time.Instant;
import java.time.ZoneOffset;

import com.devarena.conversation.entity.Conversation;

public record ConversationResponse(String sessionId, long projectId, String title,
                                   Instant createdAt, Instant updatedAt) {

    public static ConversationResponse from(Conversation conversation) {
        return new ConversationResponse(conversation.getSessionId(), conversation.getProjectId(),
                conversation.getTitle(), conversation.getCreatedAt().toInstant(ZoneOffset.UTC),
                conversation.getUpdatedAt().toInstant(ZoneOffset.UTC));
    }
}
