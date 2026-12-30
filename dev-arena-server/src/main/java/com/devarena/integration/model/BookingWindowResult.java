package com.devarena.integration.model;

import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 模板启动时的自测，仅供学员定位错误，不作为平台评分依据。 */
public record BookingWindowResult(String suiteVersion, String buildId, Map<String, String> results,
                                  @JsonInclude(JsonInclude.Include.NON_NULL) Integer maxDaysAhead) {

    private static final Set<String> ORIGINAL = Set.of("YESTERDAY", "PAST_TODAY", "NOW", "LATER_TODAY",
            "TOMORROW", "LAST_EVENING", "DAY_EIGHT", "BOTH_ACTIONS");
    private static final Set<String> PARAMETERIZED = Set.of("YESTERDAY", "PAST_TODAY", "NOW", "LATER_TODAY",
            "TOMORROW", "LAST_EVENING", "FIRST_OUTSIDE", "BOTH_ACTIONS");
    private static final Set<String> OUTCOMES = Set.of("PASSED", "FAILED", "ERROR");

    public BookingWindowResult {
        boolean legacy = "1".equals(suiteVersion) && maxDaysAhead == null;
        boolean current = "2".equals(suiteVersion) && maxDaysAhead != null && maxDaysAhead >= 1 && maxDaysAhead <= 30;
        if ((!legacy && !current) || buildId == null || !buildId.matches("[a-f0-9]{16}")
                || results == null || !results.keySet().equals(legacy ? ORIGINAL : PARAMETERIZED)
                || results.values().stream().anyMatch(value -> value == null || !OUTCOMES.contains(value))) {
            throw new IllegalArgumentException("预约窗口自测结果不完整");
        }
        results = Map.copyOf(results);
    }
}
