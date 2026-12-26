package com.devarena.orchestration.vo;

import com.devarena.common.response.ApiError;
import com.devarena.conversation.vo.ChatResponse;
import com.devarena.requirement.vo.ExtractionResponse;
import com.fasterxml.jackson.annotation.JsonInclude;

/** 提取失败时仍返回已提交的采访，调用方可据此仅重试分析步骤。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record InterviewResponse(
        ChatResponse chat, Long answerSequence, AnalysisStatus analysisStatus,
        ExtractionResponse extraction, ApiError analysisError
) {
    public enum AnalysisStatus { COMPLETED, PENDING, SKIPPED, FAILED }
}
