package com.devarena.requirement.dto;

import com.devarena.requirement.entity.Requirement;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 只允许校正草稿内容，不能修改甲方原话、消息位置或审核状态。 */
public record UpdateRequirementRequest(
        @NotNull(message = "请提供当前需求版本")
        @Positive(message = "需求版本必须为正整数")
        Integer version,

        @Size(max = 200, message = "标题不能超过 200 个字符")
        String title,

        @Size(max = 1000, message = "描述不能超过 1000 个字符")
        String description,

        Requirement.Kind kind,

        @Size(max = 500, message = "原因不能超过 500 个字符")
        String reason
) {
    @JsonAnySetter
    void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("草稿包含不可编辑的字段");
    }
}
