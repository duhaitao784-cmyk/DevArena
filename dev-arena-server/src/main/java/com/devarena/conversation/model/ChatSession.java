package com.devarena.conversation.model;

/** 已确定甲方场景的会话。只传递标识，不携带提示词或聊天历史。 */
public record ChatSession(String sessionId, String scenarioId, Long projectId, Long conversationId) {

    public static final String SCENARIO_ID = "scenarioId";

    public ChatSession(String sessionId, String scenarioId) {
        this(sessionId, scenarioId, null, null);
    }
}
