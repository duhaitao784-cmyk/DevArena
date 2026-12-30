package com.devarena.requirement.model;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

/** 修改项目的 booking-window.maxDaysAhead。来源编号可以区分 7 → 10 → 7 的两个基准。 */
public record BookingWindowChange(
        @NotNull @PositiveOrZero Long baseChangeId,
        @NotNull @Positive Integer fromDays,
        @NotNull @Positive @Max(value = 30, message = "预约上限不能超过 30 天") Integer toDays
) {
    @JsonAnySetter
    void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("预约窗口变更包含不支持的字段");
    }
}
