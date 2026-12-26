package com.devarena.agent.client;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import com.devarena.agent.core.Agent;
import com.devarena.agent.core.AgentRole;
import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.model.ChatTurn;
import com.devarena.execution.model.AgentActivity;
import com.devarena.scenario.model.ScenarioDefinition;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

@Component
public class ClientAgent implements Agent<ClientAgent.Context, String> {

    public static final AgentRole<ClientAgent> ROLE = new AgentRole<>(ClientAgent.class,
            new AgentRole.Info("client", "AI 甲方", "按当前场景和采访上下文回答业务问题",
                    List.of("CHAT", "STREAM_CHAT")));

    public record Context(ChatTurn turn, String question) {
    }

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

    @Override
    public AgentRole<ClientAgent> role() {
        return ROLE;
    }

    public Optional<String> redirect(ChatSession session, String message) {
        return ClientTurnPolicy.needsRedirect(message)
                ? Optional.of(roles.get(session.scenarioId()).redirect()) : Optional.empty();
    }

    @Override
    public String execute(Context context, AgentActivity activity) {
        var request = prompt(context.turn(), context.question());
        return activity.content(() -> request.call().chatResponse());
    }

    public Flux<String> stream(Context context, AgentActivity activity) {
        var request = prompt(context.turn(), context.question());
        return activity.stream(() -> request.stream().chatResponse());
    }

    private ChatClient.ChatClientRequestSpec prompt(ChatTurn turn, String message) {
        var session = turn.session();
        var role = roles.get(session.scenarioId());
        var topics = ClientTurnPolicy.topics(role.definition(), message);
        String systemPrompt = prompts.forTurn(role.basePrompt(), topics);
        var request = chatClient.prompt()
                .system(system -> system.text(systemPrompt)
                        .metadata(ChatSession.SCENARIO_ID, session.scenarioId()));
        if (session.projectId() == null) {
            request.advisors(SessionAdvisors.session(session.sessionId()));
        } else {
            request.messages(turn.history());
        }
        return request.user(message);
    }

    private record Role(ScenarioDefinition definition, String basePrompt, String redirect) {
    }
}
