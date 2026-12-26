package com.devarena.conversation.service;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.devarena.agent.client.ClientAgent;
import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.model.ChatTurn;
import com.devarena.execution.model.AgentActivity;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionTrace;
import com.devarena.orchestration.AgentRegistry;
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

    public ChatService(AgentRegistry agents, ChatStore store) {
        this.clientAgent = agents.require(ClientAgent.ROLE);
        this.store = store;
    }

    public String chat(ChatSession session, String message, ExecutionTrace trace) {
        return interview(session, message, trace).content();
    }

    /** 仅成功提交的 MySQL 问答有消息序号。引导回复没有入库，不能交给分析员。 */
    public record InterviewReply(String content, Long answerSequence) {
    }

    public InterviewReply interview(ChatSession session, String message, ExecutionTrace trace) {
        trace.bind(session);
        var activity = trace.begin(ClientAgent.ROLE, Operation.CHAT);
        beginTurn(session);
        try {
            var redirect = clientAgent.redirect(session, message);
            if (redirect.isPresent()) {
                activity.skip();
                return new InterviewReply(redirect.get(), null);
            }
            var turn = store.load(session);
            String reply = modelReply(turn, message, activity);
            activity.checkTime();
            Long answerSequence = store.save(turn, message, reply);
            return new InterviewReply(reply, answerSequence);
        } finally {
            endTurn(session);
        }
    }

    private String modelReply(ChatTurn turn, String message, AgentActivity activity) {
        try {
            String reply = clientAgent.execute(new ClientAgent.Context(turn, message), activity);
            if (!StringUtils.hasText(reply)) {
                throw new IllegalStateException("Empty model response");
            }
            return reply;
        } catch (RuntimeException ex) {
            throw ChatException.modelFailure(ex);
        }
    }

    public Flux<String> stream(ChatSession session, String message, ExecutionTrace trace) {
        var activity = trace.begin(ClientAgent.ROLE, Operation.STREAM_CHAT);
        // using 在正常结束、异常和客户端取消订阅时都会释放会话。
        return Flux.using(
                () -> beginTurn(session),
                active -> streamTurn(active, message, activity),
                this::endTurn)
                .onErrorMap(ex -> ex instanceof DataAccessException || ex instanceof TransactionException,
                        ApiException::databaseUnavailable);
    }

    private Flux<String> streamTurn(ChatSession session, String message, AgentActivity activity) {
        var redirect = clientAgent.redirect(session, message);
        if (redirect.isPresent()) {
            activity.skip();
            return Flux.just(redirect.get());
        }
        // JDBC 读写在独立线程执行。超时仅针对模型，不把数据库错误当成模型故障。
        return Mono.fromCallable(() -> store.load(session))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMapMany(turn -> streamReply(turn, message, activity));
    }

    private Flux<String> streamReply(ChatTurn turn, String message, AgentActivity activity) {
        var answer = new StringBuilder();
        // concatWith 只在模型正常结束后订阅写入操作。提交完成后 Controller 才能发送 done。
        Mono<String> commit = Mono.<String>fromRunnable(() -> {
            if (!StringUtils.hasText(answer)) {
                throw ChatException.modelFailure(new IllegalStateException("Empty model response"));
            }
            activity.checkTime();
            store.save(turn, message, answer.toString());
        }).subscribeOn(Schedulers.boundedElastic());
        return Flux.defer(() -> clientAgent.stream(new ClientAgent.Context(turn, message), activity))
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
