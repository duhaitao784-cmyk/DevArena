package com.devarena.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.EventFilter;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.util.Assert;

@Configuration(proxyBeanMethods = false)
public class AiConfig {

    @Bean
    SessionService sessionService() {
        return DefaultSessionService.builder()
                .sessionRepository(InMemorySessionRepository.builder().build())
                .build();
    }

    @Bean
    ChatClient clientChatClient(ChatClient.Builder builder, SessionService sessions, Environment environment) {
        if (environment.matchesProfiles("openai")) {
            Assert.hasText(environment.getProperty("spring.ai.openai.api-key"),
                    "启用 openai 模式前请设置环境变量 OPENAI_API_KEY");
        }
        return builder
                .defaultAdvisors(SessionAdvisors.builder(sessions)
                        .memory(memory -> memory.eventFilter(EventFilter.lastN(20)))
                        .build())
                .build();
    }
}
