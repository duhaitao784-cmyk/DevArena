package com.devarena.orchestration.controller;

import java.util.Map;

import com.devarena.conversation.controller.ChatEndpoint;
import com.devarena.conversation.dto.ChatRequest;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.orchestration.InterviewOrchestrator;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping(value = "/api/v1/workflows",
        produces = {"application/json", "application/*+json"})
public class WorkflowController {

    private final InterviewOrchestrator interviews;
    private final ChatEndpoint endpoint;

    public WorkflowController(InterviewOrchestrator interviews, ChatEndpoint endpoint) {
        this.interviews = interviews;
        this.endpoint = endpoint;
    }

    @PostMapping("/interview")
    public ResponseEntity<?> interview(@Valid @RequestBody ChatRequest request,
                                       @RequestParam @Size(max = 0) Map<String, String> query,
                                       HttpServletResponse response) {
        return endpoint.run(Operation.INTERVIEW, request, response, (session, trace) ->
                interviews.interview(session, request.message(), request.firstTurnOnly(), trace));
    }
}
