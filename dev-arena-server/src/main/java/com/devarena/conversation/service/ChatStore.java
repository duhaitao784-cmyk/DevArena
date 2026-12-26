package com.devarena.conversation.service;

import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.model.ChatTurn;
import com.devarena.scenario.model.Scenario;

/** 场景绑定与完整问答共用同一个存储。requested 为空时已有会话仍沿用原场景。 */
public interface ChatStore {

    ChatSession bind(String sessionId, Long projectId, Scenario requested, Scenario defaultScenario);

    ChatTurn load(ChatSession session);

    void save(ChatTurn turn, String question, String answer);
}
