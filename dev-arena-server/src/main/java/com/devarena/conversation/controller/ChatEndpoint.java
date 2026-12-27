package com.devarena.conversation.controller;

import java.util.function.BiFunction;

import com.devarena.common.exception.ApiException;
import com.devarena.conversation.dto.ChatRequest;
import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.service.ChatSessionService;
import com.devarena.conversation.vo.ChatResponse;
import com.devarena.execution.ExecutionMonitor;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionTrace;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import reactor.core.publisher.Flux;

/** 聊天与联合采访共用的 HTTP 边界。仅在绑定成功后返回可恢复的公开标识。 */
@Component
public class ChatEndpoint {

    private final ChatSessionService sessions;
    private final ExecutionMonitor monitor;

    public ChatEndpoint(ChatSessionService sessions, ExecutionMonitor monitor) {
        this.sessions = sessions;
        this.monitor = monitor;
    }

    private ChatSession bind(ChatRequest request, HttpServletResponse response) {
        var session = sessions.resolve(request.sessionId(), request.scenarioId(), request.projectId());
        response.setHeader("X-Session-Id", session.sessionId());
        if (session.projectId() != null) {
            response.setHeader("X-Project-Id", session.projectId().toString());
        }
        return session;
    }

    public ResponseEntity<?> run(Operation operation, ChatRequest request, HttpServletResponse response,
                                  BiFunction<ChatSession, ExecutionTrace, ?> task) {
        var session = bind(request, response);
        try {
            return ResponseEntity.ok(monitor.run(operation, response, trace -> task.apply(session, trace)));
        } catch (ApiException ex) {
            return failure(session, ex);
        } catch (DataAccessException | TransactionException ex) {
            return failure(session, ApiException.databaseUnavailable(ex));
        }
    }

    private ResponseEntity<ChatError> failure(ChatSession session, ApiException ex) {
        return ResponseEntity.status(ex.status()).contentType(MediaType.APPLICATION_JSON)
                .body(ChatError.from(session, ex));
    }

    Flux<ServerSentEvent<Object>> stream(ChatRequest request, HttpServletResponse response,
                                         BiFunction<ChatSession, ExecutionTrace, Flux<String>> task) {
        var session = bind(request, response);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        return monitor.stream(session, response, trace -> task.apply(session, trace))
                .map(text -> event("delta", new ChatResponse(session, text)))
                .concatWithValues(event("done", new ChatResponse(session, "")))
                .onErrorResume(ApiException.class, ex -> Flux.just(event("error", ChatError.from(session, ex))));
    }

    private ServerSentEvent<Object> event(String name, Object data) {
        return ServerSentEvent.builder(data).event(name).build();
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ChatError(String code, String message, String sessionId, String scenarioId, Long projectId) {

        static ChatError from(ChatSession session, ApiException ex) {
            var error = ex.error();
            return new ChatError(error.code(), error.message(), session.sessionId(), session.scenarioId(),
                    session.projectId());
        }
    }
}
