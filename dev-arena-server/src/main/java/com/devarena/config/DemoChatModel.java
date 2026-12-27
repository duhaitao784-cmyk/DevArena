package com.devarena.config;

import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;

import com.devarena.agent.client.ClientTurnPolicy;
import com.devarena.conversation.model.ChatSession;
import com.devarena.scenario.model.BusinessRule;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import reactor.core.publisher.Flux;

/** 离线联调使用固定文案，仍然走真实的 ChatClient 和会话链路。 */
@Component
@ConditionalOnProperty(name = "spring.ai.model.chat", havingValue = "none")
public class DemoChatModel implements ChatModel {

    private final ScenarioService scenarios;

    public DemoChatModel(ScenarioService scenarios) {
        this.scenarios = scenarios;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        if (prompt.getOptions() instanceof ToolCallingChatOptions options
                && !CollectionUtils.isEmpty(options.getToolCallbacks())) {
            return DemoRequirementQuestions.call(prompt);
        }
        return response(String.join("", parts(prompt)));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        var stop = ChatGenerationMetadata.builder().finishReason("stop").build();
        return Flux.fromIterable(parts(prompt))
                .delayElements(Duration.ofMillis(80))
                .map(DemoChatModel::response)
                .concatWithValues(new ChatResponse(List.of(new Generation(new AssistantMessage(""), stop))));
    }

    private List<String> parts(Prompt prompt) {
        String id = (String) prompt.getSystemMessage().getMetadata().get(ChatSession.SCENARIO_ID);
        var definition = scenarios.findById(id).orElseThrow();
        String message = prompt.getUserMessage().getText();
        var topics = ClientTurnPolicy.topics(definition, message);
        if (!topics.isEmpty()) {
            String answer = topics.stream().map(BusinessRule::renderedStatement).collect(Collectors.joining());
            return List.of("【本地演示】", answer);
        }
        if (!"study-room".equals(id)) {
            String topic = "我想和你聊聊" + definition.scenario().brief().name() + "。";
            if (prompt.getUserMessages().size() > 1) {
                topic = definition.rules().stream()
                        .filter(rule -> rule.disclosure() == BusinessRule.Disclosure.OPENING)
                        .map(BusinessRule::renderedStatement)
                        .findFirst().orElse(topic);
            }
            return List.of("【本地演示】", "我是" + definition.client().displayName() + "。", topic);
        }
        if (message.contains("座位")) {
            var count = definition.scenario().context().get("seatCount");
            if (count != null) {
                return List.of("【本地演示】", "我们店有 " + count + " 个座位，", "我希望顾客能自己选时间和座位。");
            }
        }
        if (prompt.getUserMessages().size() > 1) {
            return List.of("【本地演示】", "说到刚才的预约，", "上周两位顾客同一时间订到了同一个位置。");
        }
        return List.of("【本地演示】", "我经营着一家自习室，", "想把手写的预约登记本换成线上预约系统。");
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
