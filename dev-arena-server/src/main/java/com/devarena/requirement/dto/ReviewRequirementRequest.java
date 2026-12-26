package com.devarena.requirement.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 审核针对学员已读过的版本，不允许在确认时同时改写内容。 */
public record ReviewRequirementRequest(
        @NotNull(message = "请提供当前需求版本")
        @Positive(message = "需求版本必须为正整数")
        Integer version,

        @Size(max = 500, message = "原因不能超过 500 个字符")
        String reason
) {
    @JsonAnySetter
    void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("审核只接受版本号和原因");
    }
}
