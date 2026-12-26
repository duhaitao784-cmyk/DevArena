package com.devarena.orchestration.controller;

import com.devarena.conversation.dto.ChatRequest;
import com.devarena.orchestration.InterviewOrchestrator;
import com.devarena.orchestration.vo.InterviewResponse;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping("/api/v1/workflows")
public class WorkflowController {

    private final InterviewOrchestrator interviews;

    public WorkflowController(InterviewOrchestrator interviews) {
        this.interviews = interviews;
    }

    @PostMapping("/interview")
    public InterviewResponse interview(@Valid @RequestBody ChatRequest request) {
        return interviews.interview(request);
    }
}
