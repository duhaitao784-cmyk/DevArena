package com.devarena.conversation.model;

import java.util.List;

import org.springframework.ai.chat.messages.Message;

/** 一轮对话开始时读取的历史快照。序号同时用于检测其他进程的并发写入。 */
public record ChatTurn(ChatSession session, long lastSequence, List<Message> history) {

    public static final int HISTORY_LIMIT = 20;

    public ChatTurn {
        history = List.copyOf(history);
    }

    public static ChatTurn empty(ChatSession session) {
        return new ChatTurn(session, 0, List.of());
    }
}
