package com.devarena.conversation.service;

import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.model.ChatTurn;
import com.devarena.scenario.model.Scenario;
import org.springframework.ai.session.CreateSessionRequest;
import org.springframework.ai.session.SessionService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** 无数据库时沿用 Spring AI 的会话与历史窗口。 */
@Component
@Profile("!mysql")
public class InMemoryChatStore implements ChatStore {

    private final SessionService sessions;

    public InMemoryChatStore(SessionService sessions) {
        this.sessions = sessions;
    }

    @Override
    public ChatSession bind(String sessionId, Long projectId, Scenario requested, Scenario defaultScenario) {
        if (projectId != null) {
            throw new ApiException(HttpStatus.CONFLICT, "MYSQL_DISABLED", "使用训练项目需要启用 mysql Profile");
        }
        var session = sessions.findOrCreate(CreateSessionRequest.builder()
                .id(sessionId)
                .metadata(ChatSession.SCENARIO_ID, requested == null ? defaultScenario.id() : requested.id())
                .build());
        if (!(session.metadata().get(ChatSession.SCENARIO_ID) instanceof String boundId)
                || (requested != null && !requested.id().equals(boundId))) {
            throw ChatException.scenarioMismatch();
        }
        return new ChatSession(session.id(), boundId);
    }

    @Override
    public ChatTurn load(ChatSession session) {
        return ChatTurn.empty(session);
    }

    @Override
    public Long save(ChatTurn turn, String question, String answer) {
        // 内存模式的历史由 SessionAdvisors 读写，不能重复追加。
        return null;
    }
}
