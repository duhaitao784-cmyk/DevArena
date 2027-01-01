package com.devarena.integration.model;

import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 模板启动时的自测，仅供学员定位错误，不作为平台评分依据。 */
public record BookingWindowResult(String suiteVersion, String buildId, Map<String, String> results,
                                  @JsonInclude(JsonInclude.Include.NON_NULL) Integer maxDaysAhead,
                                  @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, String> existingOrders) {

    private static final Set<String> ORIGINAL = Set.of("YESTERDAY", "PAST_TODAY", "NOW", "LATER_TODAY",
            "TOMORROW", "LAST_EVENING", "DAY_EIGHT", "BOTH_ACTIONS");
    private static final Set<String> PARAMETERIZED = Set.of("YESTERDAY", "PAST_TODAY", "NOW", "LATER_TODAY",
            "TOMORROW", "LAST_EVENING", "FIRST_OUTSIDE", "BOTH_ACTIONS");
    private static final Set<String> OUTCOMES = Set.of("PASSED", "FAILED", "ERROR");

    public BookingWindowResult(String suiteVersion, String buildId, Map<String, String> results, Integer maxDaysAhead) {
        this(suiteVersion, buildId, results, maxDaysAhead, null);
    }

    public BookingWindowResult {
        boolean legacy = "1".equals(suiteVersion) && maxDaysAhead == null;
        boolean current = "2".equals(suiteVersion) && maxDaysAhead != null && maxDaysAhead >= 1 && maxDaysAhead <= 30;
        if ((!legacy && !current) || buildId == null || !buildId.matches("[a-f0-9]{16}")
                || results == null || !results.keySet().equals(legacy ? ORIGINAL : PARAMETERIZED)
                || results.values().stream().anyMatch(value -> value == null || !OUTCOMES.contains(value))) {
            throw new IllegalArgumentException("预约窗口自测结果不完整");
        }
        results = Map.copyOf(results);
        // 旧单回查使用隔离样本，按原上限选取。它不属于基础练习的八道题。
        if (existingOrders != null) {
            if (!current || existingOrders.isEmpty() || existingOrders.size() > 30
                    || existingOrders.entrySet().stream().anyMatch(row -> !row.getKey().matches("[1-9]|[12][0-9]|30")
                    || row.getValue() == null || !OUTCOMES.contains(row.getValue()))) {
                throw new IllegalArgumentException("旧单样本结果无效");
            }
            existingOrders = Map.copyOf(existingOrders);
        }
    }
}
