package com.devarena.requirement.controller;

import java.nio.charset.StandardCharsets;
import java.util.List;

import com.devarena.conversation.dto.ChatRequest;
import com.devarena.execution.ExecutionMonitor;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.requirement.dto.AskRequirementsRequest;
import com.devarena.requirement.dto.ExtractRequirementsRequest;
import com.devarena.requirement.dto.ReviewRequirementRequest;
import com.devarena.requirement.dto.UpdateRequirementRequest;
import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.service.RequirementExtractionService;
import com.devarena.requirement.service.RequirementService;
import com.devarena.requirement.vo.ExtractionResponse;
import com.devarena.requirement.vo.RequirementAnswer;
import com.devarena.requirement.vo.RequirementChangeResponse;
import com.devarena.requirement.vo.RequirementComparisonResponse;
import com.devarena.requirement.vo.RequirementResponse;
import com.devarena.requirement.vo.RequirementSummaryResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping(value = "/api/v1/projects/{projectId}/requirements",
        produces = {"application/json", "application/*+json"})
public class RequirementController {

    private final RequirementExtractionService extraction;
    private final RequirementService requirements;
    private final ExecutionMonitor monitor;

    public RequirementController(RequirementExtractionService extraction, RequirementService requirements,
                                 ExecutionMonitor monitor) {
        this.extraction = extraction;
        this.requirements = requirements;
        this.monitor = monitor;
    }

    @PostMapping("/ask")
    public RequirementAnswer ask(@PathVariable @Positive long projectId,
                                 @Valid @RequestBody AskRequirementsRequest request, HttpServletResponse response) {
        return monitor.run(Operation.ASK_REQUIREMENTS, response,
                trace -> requirements.ask(projectId, request.question(), trace));
    }

    @PostMapping("/extract")
    public ExtractionResponse extract(@PathVariable @Positive long projectId,
                                      @Valid @RequestBody ExtractRequirementsRequest request,
                                      HttpServletResponse response) {
        return monitor.run(Operation.EXTRACT_REQUIREMENTS, response,
                trace -> extraction.extract(projectId, request.sessionId(), trace));
    }

    @GetMapping
    public List<RequirementResponse> list(@PathVariable @Positive long projectId,
                                         @RequestParam(required = false) Requirement.Status status,
                                         @RequestParam(defaultValue = "0") @Min(0) int offset,
                                         @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit) {
        return requirements.list(projectId, status, offset, limit);
    }

    @GetMapping("/summary")
    public RequirementSummaryResponse summary(@PathVariable @Positive long projectId,
            @RequestParam(required = false) @Pattern(regexp = ChatRequest.SESSION_ID_PATTERN) String sessionId) {
        return requirements.summary(projectId, sessionId);
    }

    @GetMapping(value = "/document", produces = "text/markdown")
    public ResponseEntity<String> document(@PathVariable @Positive long projectId) {
        var attachment = ContentDisposition.attachment().filename("project-" + projectId + "-requirements.md").build();
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "markdown", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, attachment.toString())
                .body(requirements.document(projectId));
    }

    @GetMapping("/{id}")
    public RequirementResponse detail(@PathVariable @Positive long projectId, @PathVariable @Positive long id) {
        return requirements.detail(projectId, id);
    }

    @PatchMapping("/{id}")
    public RequirementResponse update(@PathVariable @Positive long projectId, @PathVariable @Positive long id,
                                      @Valid @RequestBody UpdateRequirementRequest request) {
        return requirements.updateDraft(projectId, id, request);
    }

    @PostMapping("/{id}/confirm")
    public RequirementResponse confirm(@PathVariable @Positive long projectId, @PathVariable @Positive long id,
                                       @Valid @RequestBody ReviewRequirementRequest request) {
        return requirements.review(projectId, id, Requirement.Status.CONFIRMED, request);
    }

    @PostMapping("/{id}/reject")
    public RequirementResponse reject(@PathVariable @Positive long projectId, @PathVariable @Positive long id,
                                      @Valid @RequestBody ReviewRequirementRequest request) {
        return requirements.review(projectId, id, Requirement.Status.REJECTED, request);
    }

    @PostMapping("/{id}/reopen")
    public RequirementResponse reopen(@PathVariable @Positive long projectId, @PathVariable @Positive long id,
                                      @Valid @RequestBody ReviewRequirementRequest request) {
        return requirements.review(projectId, id, Requirement.Status.DRAFT, request);
    }

    @GetMapping("/{id}/changes")
    public List<RequirementChangeResponse> history(@PathVariable @Positive long projectId,
                                                  @PathVariable @Positive long id,
                                                  @RequestParam(defaultValue = "0") @Min(0) int offset,
                                                  @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit) {
        return requirements.history(projectId, id, offset, limit);
    }

    @GetMapping("/{id}/changes/{version}")
    public RequirementChangeResponse version(@PathVariable @Positive long projectId, @PathVariable @Positive long id,
                                             @PathVariable @Positive int version) {
        return requirements.version(projectId, id, version);
    }

    @GetMapping("/{id}/changes/compare")
    public RequirementComparisonResponse compare(@PathVariable @Positive long projectId,
                                                 @PathVariable @Positive long id,
                                                 @RequestParam @Positive int fromVersion,
                                                 @RequestParam @Positive int toVersion) {
        return requirements.compare(projectId, id, fromVersion, toVersion);
    }
}
