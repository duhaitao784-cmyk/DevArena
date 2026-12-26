package com.devarena.requirement.vo;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ExtractionResponse(String sessionId, int processedRounds, long extractedThrough,
                                 boolean hasMore, int duplicateCount, List<RequirementResponse> created) {

    @JsonProperty
    public int createdCount() {
        return created.size();
    }
}
