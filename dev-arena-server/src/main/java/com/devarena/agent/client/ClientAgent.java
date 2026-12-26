package com.devarena.agent.client;

import java.util.Map;
import java.util.stream.Collectors;

import com.devarena.conversation.model.ChatSession;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

@Component
public class ClientAgent {

    private final ChatClient chatClient;
    private final Map<String, String> systemPrompts;

    public ClientAgent(ChatClient clientChatClient, ScenarioService scenarios, ClientPromptBuilder prompts) {
        this.chatClient = clientChatClient;
        this.systemPrompts = scenarios.list().stream().collect(Collectors.toUnmodifiableMap(
                definition -> definition.scenario().id(), prompts::build));
    }

    public String reply(ChatSession session, String message) {
        return prompt(session, message).call().content();
    }

    public Flux<String> stream(ChatSession session, String message) {
        return prompt(session, message).stream().content();
    }

    private ChatClient.ChatClientRequestSpec prompt(ChatSession session, String message) {
        // 每次使用独立的请求对象，切换会话不会修改共享 ChatClient 的默认配置。
        return chatClient.prompt()
                .system(system -> system.text(systemPrompts.get(session.scenarioId()))
                        .metadata(ChatSession.SCENARIO_ID, session.scenarioId()))
                .advisors(SessionAdvisors.session(session.sessionId()))
                .user(message);
    }
}
