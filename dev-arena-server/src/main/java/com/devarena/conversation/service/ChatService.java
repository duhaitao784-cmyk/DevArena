package com.devarena.conversation.service;

import java.time.Duration;
import java.util.Optional;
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
        return interview(session, message, false, trace).content();
    }

    /** 仅成功提交的 MySQL 问答有消息序号。引导回复没有入库，不能交给分析员。 */
    public record InterviewReply(String content, Long answerSequence) {
    }

    public InterviewReply interview(ChatSession session, String message, boolean firstTurnOnly, ExecutionTrace trace) {
        trace.bind(session);
        var activity = trace.begin(ClientAgent.ROLE, Operation.CHAT);
        beginTurn(session);
        try {
            var prepared = prepare(session, message, firstTurnOnly, activity);
            if (prepared.redirect().isPresent()) {
                return new InterviewReply(prepared.redirect().get(), null);
            }
            var turn = prepared.turn();
            String reply = modelReply(turn, message, activity);
            activity.checkTime();
            Long answerSequence = store.save(turn, message, reply);
            return new InterviewReply(reply, answerSequence);
        } finally {
            endTurn(session);
        }
    }

    private record PreparedTurn(ChatTurn turn, Optional<String> redirect) {
    }

    private PreparedTurn prepare(ChatSession session, String message, boolean firstTurnOnly, AgentActivity activity) {
        var redirect = clientAgent.redirect(session, message);
        // 普通引导无需读取历史。启用首轮保护时，引导也必须先确认会话还没有完整问答。
        var turn = redirect.isPresent() && !firstTurnOnly ? ChatTurn.empty(session) : store.load(session);
        // 在会话占用期间检查即将交给模型的同一份快照。跨实例竞争仍由保存时的序号约束兜底。
        if (firstTurnOnly && turn.lastSequence() != 0) {
            throw ChatException.firstTurnAlreadyCommitted();
        }
        if (redirect.isPresent()) {
            activity.skip();
        }
        return new PreparedTurn(turn, redirect);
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
        return stream(session, message, false, trace);
    }

    public Flux<String> stream(ChatSession session, String message, boolean firstTurnOnly, ExecutionTrace trace) {
        var activity = trace.begin(ClientAgent.ROLE, Operation.STREAM_CHAT);
        // using 在正常结束、异常和客户端取消订阅时都会释放会话。
        return Flux.using(
                () -> beginTurn(session),
                active -> streamTurn(active, message, firstTurnOnly, activity),
                this::endTurn)
                .onErrorMap(ex -> ex instanceof DataAccessException || ex instanceof TransactionException,
                        ApiException::databaseUnavailable);
    }

    private Flux<String> streamTurn(ChatSession session, String message, boolean firstTurnOnly, AgentActivity activity) {
        // JDBC 读写在独立线程执行。超时仅针对模型，不把数据库错误当成模型故障。
        return Mono.fromCallable(() -> prepare(session, message, firstTurnOnly, activity))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMapMany(prepared -> prepared.redirect().map(Flux::just)
                        .orElseGet(() -> streamReply(prepared.turn(), message, activity)));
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
