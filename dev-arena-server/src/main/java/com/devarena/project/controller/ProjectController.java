package com.devarena.project.controller;

import java.util.List;

import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import com.devarena.project.service.ProjectService;
import com.devarena.project.vo.ProjectResponse;
import com.devarena.scenario.model.Scenario;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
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
@RequestMapping(value = "/api/v1/projects",
        produces = {"application/json", "application/*+json"})
public class ProjectController {

    private final ProjectService projects;

    public ProjectController(ProjectService projects) {
        this.projects = projects;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProjectResponse create(@Valid @RequestBody CreateProjectRequest request) {
        return ProjectResponse.from(projects.create(request));
    }

    @GetMapping
    public List<ProjectResponse> list(@RequestParam(required = false) Project.Status status,
                                      @RequestParam(required = false) @Size(max = 128) String q,
                                      @RequestParam(required = false) @Size(max = 255)
                                      @Pattern(regexp = Scenario.ID_PATTERN) String scenarioId,
                                      @RequestParam(defaultValue = "0") @Min(0) int offset,
                                      @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit) {
        return projects.list(status, q, scenarioId, offset, limit).stream().map(ProjectResponse::from).toList();
    }

    @GetMapping("/{projectId}")
    public ProjectResponse get(@PathVariable @Positive long projectId) {
        return ProjectResponse.from(projects.get(projectId));
    }

    @PatchMapping("/{projectId}")
    public ProjectResponse update(@PathVariable @Positive long projectId,
                                  @Valid @RequestBody UpdateProjectRequest request) {
        return ProjectResponse.from(projects.update(projectId, request));
    }
}
