package com.devarena.conversation.controller;

import com.devarena.common.exception.ChatException;
import com.devarena.conversation.dto.ChatRequest;
import com.devarena.conversation.service.ChatService;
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

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping
    public ChatResponse chat(@Valid @RequestBody ChatRequest request) {
        String content = chatService.chat(request.sessionId(), request.message());
        return new ChatResponse(request.sessionId(), content);
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<Object>> stream(@Valid @RequestBody ChatRequest request) {
        String id = request.sessionId();
        return chatService.stream(id, request.message())
                .map(text -> event("delta", new ChatResponse(id, text)))
                .concatWithValues(event("done", new ChatResponse(id, "")))
                .onErrorResume(ChatException.class, ex -> Flux.just(event("error", ex.error())));
    }

    private ServerSentEvent<Object> event(String name, Object data) {
        return ServerSentEvent.builder(data).event(name).build();
    }
}
