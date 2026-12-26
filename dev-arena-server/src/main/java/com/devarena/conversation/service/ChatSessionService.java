package com.devarena.conversation.service;

import com.devarena.common.exception.ChatException;
import com.devarena.conversation.model.ChatSession;
import com.devarena.scenario.service.ScenarioService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.session.CreateSessionRequest;
import org.springframework.ai.session.SessionService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class ChatSessionService {

    private static final Logger log = LoggerFactory.getLogger(ChatSessionService.class);

    private final SessionService sessions;
    private final ScenarioService scenarios;
    private final String defaultScenarioId;

    public ChatSessionService(SessionService sessions, ScenarioService scenarios,
                              @Value("${devarena.scenarios.default-id:}") String defaultId) {
        this.sessions = sessions;
        this.scenarios = scenarios;
        var scenario = scenarios.selectDefault(defaultId).scenario();
        this.defaultScenarioId = scenario.id();
        log.info("默认甲方场景 {}，版本 {}", scenario.id(), scenario.revision());
    }

    public ChatSession resolve(String sessionId, String requestedId) {
        if (requestedId != null && scenarios.findById(requestedId).isEmpty()) {
            throw ChatException.scenarioNotFound();
        }

        // 场景与历史共用 Spring AI 会话。并发首轮只会创建一次，以实际保存的场景为准。
        var session = sessions.findOrCreate(CreateSessionRequest.builder()
                .id(sessionId)
                .metadata(ChatSession.SCENARIO_ID, requestedId == null ? defaultScenarioId : requestedId)
                .build());
        if (!(session.metadata().get(ChatSession.SCENARIO_ID) instanceof String boundId)
                || (requestedId != null && !requestedId.equals(boundId))) {
            throw ChatException.scenarioMismatch();
        }
        return new ChatSession(session.id(), boundId);
    }
}
