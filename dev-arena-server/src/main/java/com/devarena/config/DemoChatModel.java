package com.devarena.config;

import java.time.Duration;
import java.util.List;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/** 离线联调使用固定文案，仍然走真实的 ChatClient 和会话链路。 */
@Component
@ConditionalOnProperty(name = "spring.ai.model.chat", havingValue = "none")
class DemoChatModel implements ChatModel {

    @Override
    public ChatResponse call(Prompt prompt) {
        return response(String.join("", parts(prompt)));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        return Flux.fromIterable(parts(prompt))
                .delayElements(Duration.ofMillis(80))
                .map(DemoChatModel::response);
    }

    private List<String> parts(Prompt prompt) {
        if (prompt.getUserMessage().getText().contains("座位")) {
            return List.of("【本地演示】", "我们店有 120 个座位，", "我希望顾客能自己选时间和座位。");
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
