package com.devarena.conversation.service;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.devarena.agent.client.ClientAgent;
import com.devarena.common.exception.ChatException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;

@Service
public class ChatService {

    private final ClientAgent clientAgent;
    private final Set<String> activeSessions = ConcurrentHashMap.newKeySet();

    public ChatService(ClientAgent clientAgent) {
        this.clientAgent = clientAgent;
    }

    public String chat(String sessionId, String message) {
        beginTurn(sessionId);
        try {
            String reply = clientAgent.reply(sessionId, message);
            if (!StringUtils.hasText(reply)) {
                throw new IllegalStateException("Empty model response");
            }
            return reply;
        } catch (RuntimeException ex) {
            throw ChatException.modelFailure(ex);
        } finally {
            activeSessions.remove(sessionId);
        }
    }

    public Flux<String> stream(String sessionId, String message) {
        // using 在正常结束、异常和客户端取消订阅时都会释放会话。
        return Flux.using(
                () -> beginTurn(sessionId),
                id -> Flux.defer(() -> clientAgent.stream(id, message))
                        .timeout(Duration.ofSeconds(60))
                        .switchIfEmpty(Flux.error(() -> new IllegalStateException("Empty model response")))
                        .onErrorMap(ChatException::modelFailure),
                activeSessions::remove);
    }

    private String beginTurn(String sessionId) {
        if (!activeSessions.add(sessionId)) {
            throw ChatException.busy();
        }
        return sessionId;
    }
}
