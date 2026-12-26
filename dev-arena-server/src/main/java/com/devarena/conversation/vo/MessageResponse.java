package com.devarena.conversation.vo;

import java.time.Instant;
import java.time.ZoneOffset;

import com.devarena.conversation.entity.ChatMessage;

public record MessageResponse(long id, long sequenceNo, ChatMessage.Role role, String content, Instant createdAt) {

    public static MessageResponse from(ChatMessage message) {
        return new MessageResponse(message.getId(), message.getSequenceNo(), message.getRole(),
                message.getContent(), message.getCreatedAt().toInstant(ZoneOffset.UTC));
    }
}
