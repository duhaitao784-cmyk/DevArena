package com.devarena.requirement;

import java.time.Instant;

import com.devarena.requirement.entity.RequirementChange;
import com.devarena.requirement.vo.RequirementChangeResponse;
import com.devarena.requirement.vo.RequirementComparisonResponse;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class RequirementComparisonTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void excludesTechnicalFieldsAndHandlesMissingLegacyKind() {
        var first = snapshot(1, """
                {"version":1,"title":"预约","status":"DRAFT","updatedAt":"2026-01-01","kind":null}
                """);
        var second = snapshot(2, """
                {"version":2,"title":"预约","status":"DRAFT","updatedAt":"2026-02-02"}
                """);
        var third = snapshot(3, """
                {"version":3,"title":"预约","status":"CONFIRMED","kind":"FEATURE"}
                """);
        assertThat(RequirementComparisonResponse.between(7, first, second).differences()).isEmpty();
        assertThat(RequirementComparisonResponse.between(7, second, third).differences()).containsExactly(
                new RequirementComparisonResponse.Difference("kind", null, "FEATURE"),
                new RequirementComparisonResponse.Difference("status", "DRAFT", "CONFIRMED"));
    }

    private RequirementChangeResponse snapshot(int version, String json) {
        return new RequirementChangeResponse(version, RequirementChange.ChangeType.UPDATED, null,
                JSON.readTree(json), Instant.EPOCH, null);
    }
}
