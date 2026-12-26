package com.devarena.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import com.devarena.agent.requirement.AiRequirementExtractor;
import com.devarena.agent.requirement.DemoRequirementExtractor;
import com.devarena.agent.requirement.RequirementExtractor;
import com.devarena.conversation.model.ChatTurn;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.EventFilter;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.io.Resource;
import org.springframework.util.Assert;

@Configuration(proxyBeanMethods = false)
public class AiConfig {

    @Bean
    @Profile("!mysql")
    SessionService sessionService() {
        return DefaultSessionService.builder()
                .sessionRepository(InMemorySessionRepository.builder().build())
                .build();
    }

    @Bean
    ChatClient clientChatClient(ChatClient.Builder builder, ObjectProvider<SessionService> sessions,
                                Environment environment) {
        if (environment.matchesProfiles("openai")) {
            Assert.hasText(environment.getProperty("spring.ai.openai.api-key"),
                    "启用 openai 模式前请设置环境变量 OPENAI_API_KEY");
        }
        // MySQL 模式直接向每次请求提供已提交的历史，不再维护第二份内存记录。
        if (!environment.matchesProfiles("mysql")) {
            builder.defaultAdvisors(SessionAdvisors.builder(sessions.getObject())
                    .memory(memory -> memory.eventFilter(EventFilter.lastN(ChatTurn.HISTORY_LIMIT)))
                    .build());
        }
        return builder.build();
    }

    @Bean
    @Profile("mysql")
    RequirementExtractor requirementExtractor(ChatModel model,
            @Value("${spring.ai.model.chat:none}") String provider,
            @Value("classpath:prompts/requirement-extractor.txt") Resource prompt) throws IOException {
        if ("none".equals(provider)) {
            return new DemoRequirementExtractor();
        }
        // 提取器只读本批采访，不继承甲方角色、聊天记忆或其他会话的消息。
        return new AiRequirementExtractor(ChatClient.create(model), prompt.getContentAsString(StandardCharsets.UTF_8));
    }
}
