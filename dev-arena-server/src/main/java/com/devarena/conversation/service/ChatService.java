package com.devarena.conversation.service;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.devarena.agent.client.ClientAgent;
import com.devarena.common.exception.ChatException;
import com.devarena.conversation.model.ChatSession;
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

    public String chat(ChatSession session, String message) {
        beginTurn(session);
        try {
            String reply = clientAgent.reply(session, message);
            if (!StringUtils.hasText(reply)) {
                throw new IllegalStateException("Empty model response");
            }
            return reply;
        } catch (RuntimeException ex) {
            throw ChatException.modelFailure(ex);
        } finally {
            endTurn(session);
        }
    }

    public Flux<String> stream(ChatSession session, String message) {
        // using 在正常结束、异常和客户端取消订阅时都会释放会话。
        return Flux.using(
                () -> beginTurn(session),
                active -> Flux.defer(() -> clientAgent.stream(active, message))
                        .timeout(Duration.ofSeconds(60))
                        .switchIfEmpty(Flux.error(() -> new IllegalStateException("Empty model response")))
                        .onErrorMap(ChatException::modelFailure),
                this::endTurn);
    }

    private ChatSession beginTurn(ChatSession session) {
        if (!activeSessions.add(session.sessionId())) {
            throw ChatException.busy();
        }
        return session;
    }

    private void endTurn(ChatSession session) {
        activeSessions.remove(session.sessionId());
    }
}
