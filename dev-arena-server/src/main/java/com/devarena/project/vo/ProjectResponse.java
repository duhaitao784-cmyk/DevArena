package com.devarena.project.vo;

import java.time.Instant;
import java.time.ZoneOffset;

import com.devarena.project.entity.Project;

public record ProjectResponse(long id, String name, String scenarioId, int scenarioRevision,
                              Project.Status status, Instant createdAt, Instant updatedAt) {

    public static ProjectResponse from(Project project) {
        return new ProjectResponse(project.getId(), project.getName(), project.getScenarioId(),
                project.getScenarioRevision(), project.getStatus(),
                project.getCreatedAt().toInstant(ZoneOffset.UTC), project.getUpdatedAt().toInstant(ZoneOffset.UTC));
    }
}
