package com.devarena.integration.model;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookingWindowResultTest {

    private static final String BUILD = "aabbccdd00112233";
    private static final Map<String, String> CURRENT = Map.of("YESTERDAY", "PASSED", "PAST_TODAY", "PASSED",
            "NOW", "PASSED", "LATER_TODAY", "PASSED", "TOMORROW", "PASSED", "LAST_EVENING", "PASSED",
            "FIRST_OUTSIDE", "PASSED", "BOTH_ACTIONS", "PASSED");

    @Test
    void existingOrdersStayOptionalAndMustUseKnownDaysAndOutcomes() {
        var tests = new BookingWindowResult("2", BUILD, CURRENT, 7, Map.of("10", "FAILED", "30", "ERROR"));
        assertThat(tests.existingOrders()).containsEntry("10", "FAILED");
        for (String key : List.of("0", "-1", "01", "31", " 7")) {
            assertThatThrownBy(() -> new BookingWindowResult("2", BUILD, CURRENT, 7, Map.of(key, "PASSED")))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new BookingWindowResult("2", BUILD, CURRENT, 7, Map.of("7", "UNKNOWN")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void selfTestsHaveAnIndependentBoundedTargetAndKeepTheOriginalContractReadable() {
        for (int days : List.of(1, 7, 10, 30)) {
            assertThat(new BookingWindowResult("2", BUILD, CURRENT, days).maxDaysAhead()).isEqualTo(days);
        }
        var original = new HashMap<>(CURRENT);
        original.put("DAY_EIGHT", original.remove("FIRST_OUTSIDE"));
        assertThat(new BookingWindowResult("1", BUILD, original, null).maxDaysAhead()).isNull();
        for (Integer days : new Integer[]{null, 0, 31}) {
            assertThatThrownBy(() -> new BookingWindowResult("2", BUILD, CURRENT, days))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new BookingWindowResult("1", BUILD, original, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BookingWindowResult("2", BUILD, original, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BookingWindowResult("1", BUILD, CURRENT, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
