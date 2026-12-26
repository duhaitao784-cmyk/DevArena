package com.devarena.requirement.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AskRequirementsRequest(
        @NotBlank(message = "需求问题不能为空")
        @Size(max = 1000, message = "需求问题不能超过 1000 个字符")
        String question
) {
    @JsonAnySetter
    void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("需求问答仅接受问题文本");
    }
}
