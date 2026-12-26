package com.devarena.conversation.service;

import com.devarena.common.exception.ChatException;
import com.devarena.conversation.model.ChatSession;
import com.devarena.scenario.model.Scenario;
import com.devarena.scenario.service.ScenarioService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class ChatSessionService {

    private static final Logger log = LoggerFactory.getLogger(ChatSessionService.class);

    private final ChatStore store;
    private final ScenarioService scenarios;
    private final Scenario defaultScenario;

    public ChatSessionService(ChatStore store, ScenarioService scenarios,
                              @Value("${devarena.scenarios.default-id:}") String defaultId) {
        this.store = store;
        this.scenarios = scenarios;
        this.defaultScenario = scenarios.selectDefault(defaultId).scenario();
        log.info("默认甲方场景 {}，版本 {}", defaultScenario.id(), defaultScenario.revision());
    }

    public ChatSession resolve(String sessionId, String requestedId) {
        return resolve(sessionId, requestedId, null);
    }

    public ChatSession resolve(String sessionId, String requestedId, Long projectId) {
        Scenario requested = requestedId == null ? null
                : scenarios.findById(requestedId).orElseThrow(ChatException::scenarioNotFound).scenario();
        return store.bind(sessionId, projectId, requested, defaultScenario);
    }
}
