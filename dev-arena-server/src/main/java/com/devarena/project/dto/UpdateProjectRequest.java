package com.devarena.project.dto;

import com.devarena.project.entity.Project;
import jakarta.validation.constraints.Size;

public record UpdateProjectRequest(
        @Size(max = 128, message = "项目名称不能超过 128 个字符")
        String name,
        Project.Status status
) {
}
