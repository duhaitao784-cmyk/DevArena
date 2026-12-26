package com.devarena.requirement.vo;

import java.time.Instant;

import com.devarena.requirement.entity.Requirement;

/** 原话和会话位置供学员核对。不会返回甲方提示词或场景中的隐藏规则。 */
public record RequirementResponse(
        long id, long projectId, String title, String description, Requirement.Kind kind,
        Requirement.Status status, int version, Long sourceMessageId, String sourceQuote,
        String sourceSessionId, Long sourceSequenceNo, Instant createdAt, Instant updatedAt
) {
}
