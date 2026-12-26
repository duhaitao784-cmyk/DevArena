package com.devarena.execution.model;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** 服务端配置的单次执行上限。客户端无法通过请求体调高。 */
@ConfigurationProperties("devarena.execution")
@Validated
public record ExecutionLimits(
        @Positive int maxModelCalls,
        @Min(0) @Max(TOOL_CEILING) int maxToolCalls,
        @Positive int maxTotalTokens,
        @Positive int maxOutputTokens,
        @Min(1) @Max(119999) long timeoutMs) {

    public static final int TOOL_CEILING = 4;
}
