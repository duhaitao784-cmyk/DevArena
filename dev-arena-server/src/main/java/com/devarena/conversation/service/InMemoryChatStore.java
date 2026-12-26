package com.devarena.conversation.service;

import java.util.List;

import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.model.ChatTurn;
import com.devarena.scenario.model.Scenario;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.session.CreateSessionRequest;
import org.springframework.ai.session.EventFilter;
import org.springframework.ai.session.SessionEvent;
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
        String id = session.sessionId();
        long version = sessions.getEventVersion(id);
        var history = sessions.getEvents(id, EventFilter.lastN(ChatTurn.HISTORY_LIMIT))
                .stream().map(SessionEvent::getMessage).toList();
        return new ChatTurn(session, version, history);
    }

    @Override
    public Long save(ChatTurn turn, String question, String answer) {
        // 模型和预算检查都通过后才成对追加，避免超时或截断的问答进入下一轮。
        String id = turn.session().sessionId();
        var messages = List.of(
                SessionEvent.builder().sessionId(id).message(new UserMessage(question)).build(),
                SessionEvent.builder().sessionId(id).message(new AssistantMessage(answer)).build());
        if (!sessions.appendEvents(id, messages, turn.lastSequence())) {
            throw ChatException.busy();
        }
        return null;
    }
}
