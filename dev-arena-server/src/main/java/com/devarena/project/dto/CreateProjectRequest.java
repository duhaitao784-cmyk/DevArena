package com.devarena.project.dto;

import com.devarena.scenario.model.Scenario;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateProjectRequest(
        @NotBlank(message = "项目名称不能为空")
        @Size(max = 128, message = "项目名称不能超过 128 个字符")
        String name,

        @NotBlank(message = "请选择项目场景")
        @Size(max = 255, message = "场景 ID 过长")
        @Pattern(regexp = Scenario.ID_PATTERN, message = "场景 ID 格式不正确")
        String scenarioId
) {
}
