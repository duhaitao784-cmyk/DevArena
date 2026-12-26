package com.devarena.integration.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record BindApplicationRequest(
        @NotNull(message = "请提供当前接入版本") @PositiveOrZero(message = "接入版本不能为负数") Integer version,
        @NotBlank(message = "请提供学员应用运行地址") @Size(max = 64, message = "运行地址过长") String baseUrl) {

    @JsonAnySetter
    void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("仅接受接入版本和学员应用地址");
    }
}
