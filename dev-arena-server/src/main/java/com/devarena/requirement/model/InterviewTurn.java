package com.devarena.requirement.model;

/** 提问仅提供上下文，只有甲方回答的消息 ID 可以作为需求来源。 */
public record InterviewTurn(String question, long sourceMessageId, String answer) {
}
