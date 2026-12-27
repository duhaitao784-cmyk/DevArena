package com.devarena.requirement.controller;

import java.util.List;

import com.devarena.requirement.dto.CreateChangeRequest;
import com.devarena.requirement.dto.ReviewRequirementRequest;
import com.devarena.requirement.entity.RequirementChangeRequest;
import com.devarena.requirement.service.ChangeRequestService;
import com.devarena.requirement.vo.ChangeRequestResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping(value = "/api/v1/projects/{projectId}/change-requests",
        produces = {"application/json", "application/*+json"})
public class ChangeRequestController {

    private final ChangeRequestService requests;

    public ChangeRequestController(ChangeRequestService requests) {
        this.requests = requests;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ChangeRequestResponse create(@PathVariable @Positive long projectId,
                                        @Valid @RequestBody CreateChangeRequest request) {
        return requests.create(projectId, request);
    }

    @GetMapping
    public List<ChangeRequestResponse> list(@PathVariable @Positive long projectId,
                                            @RequestParam(required = false) @Positive Long requirementId,
                                            @RequestParam(required = false) RequirementChangeRequest.Status status,
                                            @RequestParam(defaultValue = "0") @Min(0) int offset,
                                            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit) {
        return requests.list(projectId, requirementId, status, offset, limit);
    }

    @GetMapping("/{id}")
    public ChangeRequestResponse detail(@PathVariable @Positive long projectId, @PathVariable @Positive long id) {
        return requests.detail(projectId, id);
    }

    @PostMapping("/{id}/approve")
    public ChangeRequestResponse approve(@PathVariable @Positive long projectId, @PathVariable @Positive long id,
                                         @Valid @RequestBody ReviewRequirementRequest request) {
        return requests.approve(projectId, id, request);
    }

    @PostMapping("/{id}/reject")
    public ChangeRequestResponse reject(@PathVariable @Positive long projectId, @PathVariable @Positive long id,
                                        @Valid @RequestBody ReviewRequirementRequest request) {
        return requests.reject(projectId, id, request);
    }
}
