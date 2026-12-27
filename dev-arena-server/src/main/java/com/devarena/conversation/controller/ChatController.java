package com.devarena.conversation.controller;

import java.util.Map;

import com.devarena.conversation.dto.ChatRequest;
import com.devarena.conversation.service.ChatService;
import com.devarena.conversation.vo.ChatResponse;
import com.devarena.execution.model.ExecutionDetail.Operation;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping(value = "/api/v1/chat",
        produces = {"application/json", "application/*+json"})
public class ChatController {

    private final ChatService chat;
    private final ChatEndpoint endpoint;

    public ChatController(ChatService chat, ChatEndpoint endpoint) {
        this.chat = chat;
        this.endpoint = endpoint;
    }

    @PostMapping
    public ResponseEntity<?> chat(@Valid @RequestBody ChatRequest request,
                                  @RequestParam @Size(max = 0) Map<String, String> query,
                                  HttpServletResponse response) {
        return endpoint.run(Operation.CHAT, request, response, (session, trace) -> {
            var reply = chat.interview(session, request.message(), request.firstTurnOnly(), trace);
            return new ChatResponse(session, reply.content());
        });
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<Object>> stream(@Valid @RequestBody ChatRequest request,
                                                 @RequestParam @Size(max = 0) Map<String, String> query,
                                                 HttpServletResponse response) {
        return endpoint.stream(request, response, (session, trace) ->
                chat.stream(session, request.message(), request.firstTurnOnly(), trace));
    }
}
