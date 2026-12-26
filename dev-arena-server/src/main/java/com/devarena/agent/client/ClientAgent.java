package com.devarena.agent.client;

import java.util.Map;
import java.util.stream.Collectors;

import com.devarena.conversation.model.ChatSession;
import com.devarena.scenario.model.ScenarioDefinition;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

@Component
public class ClientAgent {

    private final ChatClient chatClient;
    private final ClientPromptBuilder prompts;
    private final Map<String, Role> roles;

    public ClientAgent(ChatClient clientChatClient, ScenarioService scenarios, ClientPromptBuilder prompts,
                       @Value("${spring.ai.model.chat:none}") String model) {
        this.chatClient = clientChatClient;
        this.prompts = prompts;
        String prefix = "none".equals(model) ? "【本地演示】" : "";
        this.roles = scenarios.list().stream().collect(Collectors.toUnmodifiableMap(
                definition -> definition.scenario().id(),
                definition -> new Role(definition, prompts.buildBase(definition),
                        prefix + "我是" + definition.client().displayName() + "，想和你聊聊"
                                + definition.scenario().brief().name() + "。你想先了解哪一步？")));
    }

    public String reply(ChatSession session, String message) {
        var role = roles.get(session.scenarioId());
        if (ClientTurnPolicy.needsRedirect(message)) {
            return role.redirect();
        }
        return prompt(session, role, message).call().content();
    }

    public Flux<String> stream(ChatSession session, String message) {
        var role = roles.get(session.scenarioId());
        if (ClientTurnPolicy.needsRedirect(message)) {
            return Flux.just(role.redirect());
        }
        return prompt(session, role, message).stream().content();
    }

    private ChatClient.ChatClientRequestSpec prompt(ChatSession session, Role role, String message) {
        var topics = ClientTurnPolicy.topics(role.definition(), message);
        String systemPrompt = prompts.forTurn(role.basePrompt(), topics);
        return chatClient.prompt()
                .system(system -> system.text(systemPrompt)
                        .metadata(ChatSession.SCENARIO_ID, session.scenarioId()))
                .advisors(SessionAdvisors.session(session.sessionId()))
                .user(message);
    }

    private record Role(ScenarioDefinition definition, String basePrompt, String redirect) {
    }
}
