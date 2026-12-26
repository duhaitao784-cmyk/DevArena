package com.devarena.requirement.vo;

import java.time.Instant;

import com.devarena.requirement.entity.RequirementChange;
import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.JsonNode;

/** 快照按写入当时的字段返回，兼容旧版本留下的 JSON。 */
public record RequirementChangeResponse(
        int version, RequirementChange.ChangeType changeType, String reason, JsonNode snapshot, Instant createdAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) Long changeRequestId
) {
}
