package com.devarena.conversation.controller;

import com.devarena.common.exception.ApiException;
import com.devarena.conversation.dto.ChatRequest;
import com.devarena.conversation.service.ChatService;
import com.devarena.conversation.service.ChatSessionService;
import com.devarena.conversation.vo.ChatResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/api/v1/chat")
public class ChatController {

    private final ChatService chatService;
    private final ChatSessionService sessions;

    public ChatController(ChatService chatService, ChatSessionService sessions) {
        this.chatService = chatService;
        this.sessions = sessions;
    }

    @PostMapping
    public ChatResponse chat(@Valid @RequestBody ChatRequest request) {
        var session = sessions.resolve(request.sessionId(), request.scenarioId(), request.projectId());
        return new ChatResponse(session, chatService.chat(session, request.message()));
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<Object>> stream(@Valid @RequestBody ChatRequest request) {
        var session = sessions.resolve(request.sessionId(), request.scenarioId(), request.projectId());
        return chatService.stream(session, request.message())
                .map(text -> event("delta", new ChatResponse(session, text)))
                .concatWithValues(event("done", new ChatResponse(session, "")))
                .onErrorResume(ApiException.class, ex -> Flux.just(event("error", ex.error())));
    }

    private ServerSentEvent<Object> event(String name, Object data) {
        return ServerSentEvent.builder(data).event(name).build();
    }
}
