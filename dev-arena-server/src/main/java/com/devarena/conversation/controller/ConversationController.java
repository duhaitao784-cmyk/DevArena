package com.devarena.conversation.controller;

import java.util.List;

import com.devarena.conversation.dto.ChatRequest;
import com.devarena.conversation.dto.CreateConversationRequest;
import com.devarena.conversation.dto.RenameConversationRequest;
import com.devarena.conversation.service.ConversationService;
import com.devarena.conversation.vo.ConversationDetailResponse;
import com.devarena.conversation.vo.ConversationResponse;
import com.devarena.conversation.vo.MessageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping(value = "/api/v1/projects/{projectId}/conversations",
        produces = {"application/json", "application/*+json"})
public class ConversationController {

    private final ConversationService conversations;

    public ConversationController(ConversationService conversations) {
        this.conversations = conversations;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationResponse create(@PathVariable @Positive long projectId,
                                       @Valid @RequestBody CreateConversationRequest request) {
        return ConversationResponse.from(conversations.create(projectId, request.title()));
    }

    @GetMapping
    public List<ConversationResponse> list(@PathVariable @Positive long projectId,
                                           @RequestParam(defaultValue = "0") @Min(0) int offset,
                                           @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit) {
        return conversations.list(projectId, offset, limit).stream().map(ConversationResponse::from).toList();
    }

    @GetMapping("/{sessionId}")
    public ConversationDetailResponse detail(
            @PathVariable @Positive long projectId,
            @PathVariable @Pattern(regexp = ChatRequest.SESSION_ID_PATTERN) String sessionId,
            @RequestParam(required = false) @Positive Long before,
            @RequestParam(defaultValue = "40") @Min(1) @Max(100) int limit) {
        return conversations.detail(projectId, sessionId, before, limit);
    }

    @PatchMapping("/{sessionId}")
    public ConversationResponse rename(
            @PathVariable @Positive long projectId,
            @PathVariable @Pattern(regexp = ChatRequest.SESSION_ID_PATTERN) String sessionId,
            @Valid @RequestBody RenameConversationRequest request) {
        return ConversationResponse.from(conversations.rename(projectId, sessionId, request.title()));
    }

    @GetMapping("/{sessionId}/messages")
    public List<MessageResponse> messages(@PathVariable @Positive long projectId,
                                          @PathVariable @Pattern(regexp = ChatRequest.SESSION_ID_PATTERN) String sessionId,
                                          @RequestParam(defaultValue = "0") @Min(0) long after,
                                          @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit) {
        return conversations.messages(projectId, sessionId, after, limit).stream().map(MessageResponse::from).toList();
    }
}
