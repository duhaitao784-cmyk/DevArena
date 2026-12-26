package com.devarena.requirement.controller;

import java.util.List;

import com.devarena.requirement.dto.ExtractRequirementsRequest;
import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.service.RequirementExtractionService;
import com.devarena.requirement.service.RequirementService;
import com.devarena.requirement.vo.ExtractionResponse;
import com.devarena.requirement.vo.RequirementResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping("/api/v1/projects/{projectId}/requirements")
public class RequirementController {

    private final RequirementExtractionService extraction;
    private final RequirementService requirements;

    public RequirementController(RequirementExtractionService extraction, RequirementService requirements) {
        this.extraction = extraction;
        this.requirements = requirements;
    }

    @PostMapping("/extract")
    public ExtractionResponse extract(@PathVariable @Positive long projectId,
                                      @Valid @RequestBody ExtractRequirementsRequest request) {
        return extraction.extract(projectId, request.sessionId());
    }

    @GetMapping
    public List<RequirementResponse> list(@PathVariable @Positive long projectId,
                                         @RequestParam(required = false) Requirement.Status status,
                                         @RequestParam(defaultValue = "0") @Min(0) int offset,
                                         @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit) {
        return requirements.list(projectId, status, offset, limit);
    }

    @GetMapping("/{id}")
    public RequirementResponse detail(@PathVariable @Positive long projectId, @PathVariable @Positive long id) {
        return requirements.detail(projectId, id);
    }
}
