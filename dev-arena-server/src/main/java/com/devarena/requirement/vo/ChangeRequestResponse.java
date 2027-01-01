package com.devarena.requirement.vo;

import java.time.Instant;

import com.devarena.requirement.entity.RequirementChangeRequest;
import com.devarena.requirement.model.BookingWindowChange;
import com.devarena.requirement.model.RequirementContent;
import com.fasterxml.jackson.annotation.JsonInclude;

public record ChangeRequestResponse(
        long id, long projectId, long requirementId, int baseVersion, RequirementChangeRequest.Status status,
        RequirementContent before, RequirementContent proposed, String reason, String impact,
        Long sourceMessageId, String sourceQuote, String sourceSessionId, Long sourceSequenceNo,
        String decisionReason, Integer appliedVersion, Instant createdAt, Instant decidedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) BookingWindowChange bookingWindowChange,
        @JsonInclude(JsonInclude.Include.NON_NULL) Long clientTaskId
) {
}
