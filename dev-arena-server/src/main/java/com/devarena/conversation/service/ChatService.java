package com.devarena.conversation.service;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.devarena.agent.client.ClientAgent;
import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.model.ChatTurn;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Service
public class ChatService {

    private final ClientAgent clientAgent;
    private final ChatStore store;
    private final Set<String> activeSessions = ConcurrentHashMap.newKeySet();

    public ChatService(ClientAgent clientAgent, ChatStore store) {
        this.clientAgent = clientAgent;
        this.store = store;
    }

    public String chat(ChatSession session, String message) {
        beginTurn(session);
        try {
            var redirect = clientAgent.redirect(session, message);
            if (redirect.isPresent()) {
                return redirect.get();
            }
            var turn = store.load(session);
            String reply = modelReply(turn, message);
            store.save(turn, message, reply);
            return reply;
        } finally {
            endTurn(session);
        }
    }

    private String modelReply(ChatTurn turn, String message) {
        try {
            String reply = clientAgent.reply(turn, message);
            if (!StringUtils.hasText(reply)) {
                throw new IllegalStateException("Empty model response");
            }
            return reply;
        } catch (RuntimeException ex) {
            throw ChatException.modelFailure(ex);
        }
    }

    public Flux<String> stream(ChatSession session, String message) {
        // using 在正常结束、异常和客户端取消订阅时都会释放会话。
        return Flux.using(
                () -> beginTurn(session),
                active -> streamTurn(active, message),
                this::endTurn)
                .onErrorMap(ex -> ex instanceof DataAccessException || ex instanceof TransactionException,
                        ApiException::databaseUnavailable);
    }

    private Flux<String> streamTurn(ChatSession session, String message) {
        var redirect = clientAgent.redirect(session, message);
        if (redirect.isPresent()) {
            return Flux.just(redirect.get());
        }
        // JDBC 读写在独立线程执行。超时仅针对模型，不把数据库错误当成模型故障。
        return Mono.fromCallable(() -> store.load(session))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMapMany(turn -> streamReply(turn, message));
    }

    private Flux<String> streamReply(ChatTurn turn, String message) {
        var answer = new StringBuilder();
        // concatWith 只在模型正常结束后订阅写入操作。提交完成后 Controller 才能发送 done。
        Mono<String> commit = Mono.<String>fromRunnable(() -> {
            if (!StringUtils.hasText(answer)) {
                throw ChatException.modelFailure(new IllegalStateException("Empty model response"));
            }
            store.save(turn, message, answer.toString());
        }).subscribeOn(Schedulers.boundedElastic());
        return Flux.defer(() -> clientAgent.stream(turn, message))
                .timeout(Duration.ofSeconds(60))
                .onErrorMap(ChatException::modelFailure)
                .doOnNext(answer::append)
                .concatWith(commit);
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
