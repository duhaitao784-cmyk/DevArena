package com.devarena.integration.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record CheckApplicationRequest(
        @NotNull(message = "请提供当前接入版本") @PositiveOrZero(message = "接入版本不能为负数") Integer version) {

    @JsonAnySetter
    void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("只能检查当前版本绑定的应用");
    }
}
