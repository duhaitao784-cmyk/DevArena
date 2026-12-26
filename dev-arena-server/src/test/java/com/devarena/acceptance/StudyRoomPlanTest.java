package com.devarena.acceptance;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.common.exception.ApiException;
import com.devarena.scenario.model.BusinessRule;
import com.devarena.scenario.model.BusinessRule.RuleKind;
import com.devarena.scenario.model.Scenario;
import com.devarena.scenario.model.ScenarioDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StudyRoomPlanTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2030-12-31T18:00:00Z"), ZoneOffset.UTC);

    @Test
    void usesTheConfiguredLocalDayAndWindowAcrossYearBoundaries() {
        var scenario = scenario("Asia/Shanghai", "10:15", "12:15", 3, RuleKind.CONSTRAINT);
        var plan = StudyRoomPlan.from(scenario, CLOCK);
        assertThat(plan.candidate()).isEqualTo(new Slot("2031-01-02", "10:15", "12:15"));
        assertThat(plan.overlap()).isEqualTo(new Slot("2031-01-02", "10:45", "11:45"));
        assertThat(plan.adjacent().startTime()).isEqualTo(plan.original().endTime());
        assertThat(plan.closed().endTime()).isEqualTo(plan.candidate().startTime());
        assertThat(plan.lastDay().date()).isEqualTo("2031-01-04");
        assertThat(plan.beyondWindow().date()).isEqualTo("2031-01-05");
    }

    @Test
    void choosesAClosedSlotAfterClosingIfOpeningAtMidnight() {
        var plan = StudyRoomPlan.from(scenario("UTC", "00:00", "23:30", 1, RuleKind.CONSTRAINT), CLOCK);
        assertThat(plan.closed()).isEqualTo(new Slot("2031-01-01", "23:30", "23:59"));
    }

    @ParameterizedTest
    @CsvSource({"Mars,08:00,23:00,7,CONSTRAINT", "UTC,08:00,23:00,0,CONSTRAINT",
            "UTC,08:00,09:59,7,CONSTRAINT", "UTC,08:00,23:00,7,PREFERENCE",
            "UTC,08:00,25:00,7,CONSTRAINT", "UTC,00:00,23:59,7,CONSTRAINT"})
    void neverGuessesMissingOrNegotiableRules(String zone, String open, String close, int days, RuleKind kind) {
        var scenario = scenario(zone, open, close, days, kind);
        assertThatThrownBy(() -> StudyRoomPlan.from(scenario, CLOCK)).isInstanceOfSatisfying(ApiException.class,
                ex -> assertThat(ex.error().code()).isEqualTo("ACCEPTANCE_RULES_UNAVAILABLE"));
    }

    private ScenarioDefinition scenario(String zone, String open, String close, int days, RuleKind kind) {
        var room = new Scenario(1, "study-room", 2, null, Map.of("timeZone", zone));
        return new ScenarioDefinition(room, null, List.of(
                rule("seat-conflict", RuleKind.CONSTRAINT, Map.of()),
                rule("opening-hours", RuleKind.FACT, Map.of("opensAt", open, "closesAt", close)),
                rule("booking-window", kind, Map.of("maxDaysAhead", days))));
    }

    private BusinessRule rule(String id, RuleKind kind, Map<String, Object> params) {
        return new BusinessRule(id, id, kind, BusinessRule.Disclosure.ON_TOPIC, List.of(), List.of(), id, params);
    }
}
