package com.devarena.agent.client;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

@Component
public class ClientAgent {

    private final ChatClient chatClient;

    public ClientAgent(ChatClient clientChatClient) {
        this.chatClient = clientChatClient;
    }

    public String reply(String sessionId, String message) {
        return prompt(sessionId, message).call().content();
    }

    public Flux<String> stream(String sessionId, String message) {
        return prompt(sessionId, message).stream().content();
    }

    private ChatClient.ChatClientRequestSpec prompt(String sessionId, String message) {
        return chatClient.prompt()
                .advisors(SessionAdvisors.session(sessionId))
                .user(message);
    }
}
