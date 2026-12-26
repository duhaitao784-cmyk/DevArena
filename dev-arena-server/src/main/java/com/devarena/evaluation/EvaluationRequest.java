package com.devarena.evaluation;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.Pattern;

public record EvaluationRequest(
        @Pattern(regexp = "DEMO|LIVE", message = "评测模式仅支持 DEMO 或 LIVE") String mode,
        @Pattern(regexp = "[a-z][a-z0-9-]{0,63}", message = "用例 ID 格式不合法") String caseId,
        @Pattern(regexp = "[a-z][a-z0-9-]{0,63}", message = "场景 ID 格式不合法") String scenarioId) {

    @JsonAnySetter
    void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("评测仅接受模式、用例 ID 和场景 ID");
    }
}
