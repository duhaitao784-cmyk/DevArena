package com.devarena.requirement.vo;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import tools.jackson.databind.JsonNode;

/** 仅比较业务字段，排除版本号和更新时间本身造成的差异。 */
public record RequirementComparisonResponse(
        long requirementId, int fromVersion, int toVersion, List<Difference> differences
) {
    public record Difference(String field, String before, String after) {
    }

    public static RequirementComparisonResponse between(long id, RequirementChangeResponse from,
                                                         RequirementChangeResponse to) {
        var differences = new ArrayList<Difference>();
        for (String field : List.of("title", "description", "kind", "status")) {
            String before = value(from.snapshot(), field);
            String after = value(to.snapshot(), field);
            if (!Objects.equals(before, after)) {
                differences.add(new Difference(field, before, after));
            }
        }
        return new RequirementComparisonResponse(id, from.version(), to.version(), List.copyOf(differences));
    }

    private static String value(JsonNode snapshot, String field) {
        return snapshot.path(field).asString(null);
    }
}
