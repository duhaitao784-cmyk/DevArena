package com.devarena.agent.client;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import com.devarena.acceptance.BookingWindowRules;
import com.devarena.agent.core.Agent;
import com.devarena.agent.core.AgentRole;
import com.devarena.clienttask.ClientTaskInterview;
import com.devarena.clienttask.DeliveryFeedback;
import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.model.ChatTurn;
import com.devarena.execution.model.AgentActivity;
import com.devarena.scenario.model.BusinessRule;
import com.devarena.scenario.model.ScenarioDefinition;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

@Component
public class ClientAgent implements Agent<ClientAgent.Context, String> {

    public static final String DEMO_ANSWER = "demoTopicAnswer";

    public static final AgentRole<ClientAgent> ROLE = new AgentRole<>(ClientAgent.class,
            new AgentRole.Info("client", "AI 甲方", "回答场景中的业务问题，根据交付验收结果提出反馈",
                    List.of("CHAT", "STREAM_CHAT", "REVIEW_DELIVERY")));

    public record Context(ChatTurn turn, String question) {
    }

    private final ChatClient chatClient;
    private final DeliveryVoice delivery;
    private final ClientPromptBuilder prompts;
    private final Map<String, Role> roles;
    private final Optional<BookingWindowRules> windows;
    private final Optional<ClientTaskInterview> tasks;
    private final boolean demo;

    public ClientAgent(ChatClient clientChatClient, ChatModel chatModel, ScenarioService scenarios, ClientPromptBuilder prompts,
                       @Value("${spring.ai.model.chat:none}") String model, Optional<BookingWindowRules> windows,
                       Optional<ClientTaskInterview> tasks) {
        this.chatClient = clientChatClient;
        this.delivery = new DeliveryVoice(chatModel);
        this.prompts = prompts;
        this.windows = windows;
        this.tasks = tasks;
        this.demo = "none".equals(model);
        String prefix = demo ? "【本地演示】" : "";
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
        var request = prompt(context.turn(), context.question()).options(activity.outputOptions());
        return activity.content(() -> request.call().chatResponse());
    }

    public Flux<String> stream(Context context, AgentActivity activity) {
        var request = prompt(context.turn(), context.question()).options(activity.outputOptions());
        return activity.stream(() -> request.stream().chatResponse());
    }

    /** 交付评语使用单独的业务摘要，不引入聊天记忆或工具。 */
    public String reviewDelivery(DeliveryFeedback facts, AgentActivity activity) {
        String comment = delivery.comment(facts, activity);
        activity.checkTime();
        return comment;
    }

    private ChatClient.ChatClientRequestSpec prompt(ChatTurn turn, String message) {
        var session = turn.session();
        var role = roles.get(session.scenarioId());
        var topics = ClientTurnPolicy.topics(role.definition(), message).stream()
                .map(topic -> session.projectId() != null && "study-room".equals(session.scenarioId())
                        ? windows.map(rules -> rules.forInterview(session.projectId(), topic)).orElse(topic) : topic)
                .toList();
        var brief = tasks.flatMap(task -> task.forTurn(session, message));
        String systemPrompt = prompts.forTurn(role.basePrompt(), topics)
                + brief.map(ClientTaskInterview.Brief::instruction).orElse("");
        boolean mentionsWindow = topics.stream().anyMatch(topic -> "booking-window".equals(topic.id()));
        return chatClient.prompt()
                .system(system -> {
                    system.text(systemPrompt).metadata(ChatSession.SCENARIO_ID, session.scenarioId());
                    if (demo) {
                        String answer = topics.stream().map(BusinessRule::renderedStatement).collect(Collectors.joining());
                        if ((topics.isEmpty() || mentionsWindow) && brief.isPresent()) {
                            answer += brief.get().answer(mentionsWindow);
                        }
                        if (!answer.isEmpty()) {
                            system.metadata(DEMO_ANSWER, answer);
                        }
                    }
                })
                .messages(turn.history()).user(message);
    }

    private record Role(ScenarioDefinition definition, String basePrompt, String redirect) {
    }
}
