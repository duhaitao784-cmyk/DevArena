package com.devarena.requirement.dto;

import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.model.BookingWindowChange;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CreateChangeRequest(
        @NotNull(message = "请选择要变更的需求")
        @Positive(message = "需求 ID 必须为正整数")
        Long requirementId,

        @NotNull(message = "请提供当前需求版本")
        @Positive(message = "需求版本必须为正整数")
        Integer version,

        @Size(max = 200, message = "标题不能超过 200 个字符")
        String title,

        @Size(max = 1000, message = "描述不能超过 1000 个字符")
        String description,

        Requirement.Kind kind,

        @NotBlank(message = "请说明变更原因")
        @Size(max = 500, message = "变更原因不能超过 500 个字符")
        String reason,

        @NotBlank(message = "请说明变更影响")
        @Size(max = 1000, message = "变更影响不能超过 1000 个字符")
        String impact,

        @Positive(message = "来源消息 ID 必须为正整数")
        Long sourceMessageId,

        @Size(max = 600, message = "甲方原话不能超过 600 个字符")
        String sourceQuote,

        @Valid BookingWindowChange bookingWindowChange
) {
    @JsonAnySetter
    void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("变更申请包含不支持的字段");
    }
}
