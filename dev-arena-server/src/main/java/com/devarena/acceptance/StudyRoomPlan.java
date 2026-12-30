package com.devarena.acceptance;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.common.exception.ApiException;
import com.devarena.scenario.model.BusinessRule;
import com.devarena.scenario.model.ScenarioDefinition;
import org.springframework.http.HttpStatus;

import static com.devarena.scenario.model.BusinessRule.RuleKind.CONSTRAINT;
import static com.devarena.scenario.model.BusinessRule.RuleKind.FACT;

/** 营业时间和时区来自场景，预约上限来自本轮冻结的项目规则。 */
public record StudyRoomPlan(Slot lastDay, Slot beyondWindow, Slot closed, Slot candidate, Slot original,
                            Slot overlap, Slot adjacent, BookingWindowRules.Rule rule) {

    static int defaultDays(ScenarioDefinition scenario) {
        Object days = rule(scenario, "booking-window", CONSTRAINT).params().get("maxDaysAhead");
        if (!(days instanceof Integer maxDays) || maxDays < 1) {
            throw unsupported();
        }
        return maxDays;
    }

    public static StudyRoomPlan from(ScenarioDefinition scenario, Clock clock) {
        return from(scenario, clock, new BookingWindowRules.Rule(defaultDays(scenario), 0, null, null));
    }

    static StudyRoomPlan from(ScenarioDefinition scenario, Clock clock, BookingWindowRules.Rule window) {
        try {
            var zone = ZoneId.of(text(scenario.scenario().context().get("timeZone")));
            var today = LocalDate.now(clock.withZone(zone));
            var tomorrow = today.plusDays(1);
            rule(scenario, "seat-conflict", CONSTRAINT);
            int maxDays = window.maxDaysAhead();
            if (maxDays < 1 || today.plusDays(maxDays + 1L).getYear() > 9999) {
                throw unsupported();
            }
            var hours = rule(scenario, "opening-hours", FACT).params();
            int open = minute(text(hours.get("opensAt")));
            int close = minute(text(hours.get("closesAt")));
            if (close - open < 120 || open == 0 && close == 1439) {
                throw unsupported();
            }
            int start = close - open >= 180 ? open + 60 : open;
            var closed = open > 0 ? slot(tomorrow, Math.max(0, open - 60), open)
                    : slot(tomorrow, close, Math.min(1439, close + 60));
            return new StudyRoomPlan(slot(today.plusDays(maxDays), start, start + 60),
                    slot(today.plusDays(maxDays + 1L), start, start + 60), closed,
                    slot(tomorrow, start, start + 120), slot(tomorrow, start, start + 60),
                    slot(tomorrow, start + 30, start + 90), slot(tomorrow, start + 60, start + 120), window);
        } catch (DateTimeException ex) {
            throw unsupported();
        }
    }

    private static BusinessRule rule(ScenarioDefinition scenario, String id, BusinessRule.RuleKind kind) {
        return scenario.rules().stream().filter(item -> item.id().equals(id) && item.kind() == kind).findFirst()
                .orElseThrow(StudyRoomPlan::unsupported);
    }

    private static String text(Object value) {
        if (value instanceof String string) {
            return string;
        }
        throw unsupported();
    }

    private static int minute(String time) {
        if (!time.matches("[0-9]{2}:[0-9]{2}")) {
            throw unsupported();
        }
        return LocalTime.parse(time).toSecondOfDay() / 60;
    }

    private static Slot slot(LocalDate date, int start, int end) {
        return new Slot(date.toString(), LocalTime.ofSecondOfDay(start * 60L).toString(),
                LocalTime.ofSecondOfDay(end * 60L).toString());
    }

    private static ApiException unsupported() {
        return new ApiException(HttpStatus.CONFLICT, "ACCEPTANCE_RULES_UNAVAILABLE",
                "请核对当前自习室场景的时区、营业时间事实、座位冲突及预约窗口约束");
    }
}
