package com.devarena.orchestration.controller;

import com.devarena.conversation.dto.ChatRequest;
import com.devarena.execution.ExecutionMonitor;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.orchestration.InterviewOrchestrator;
import com.devarena.orchestration.vo.InterviewResponse;
import jakarta.servlet.http.HttpServletResponse;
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
    private final ExecutionMonitor monitor;

    public WorkflowController(InterviewOrchestrator interviews, ExecutionMonitor monitor) {
        this.interviews = interviews;
        this.monitor = monitor;
    }

    @PostMapping("/interview")
    public InterviewResponse interview(@Valid @RequestBody ChatRequest request, HttpServletResponse response) {
        return monitor.run(Operation.INTERVIEW, response, trace -> interviews.interview(request, trace));
    }
}
