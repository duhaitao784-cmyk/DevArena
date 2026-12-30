package com.devarena.studyroom;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static com.devarena.studyroom.BookingWindowSelfTest.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 练习自测。用 IDEA 运行本类，或显式执行 mvn -Dtest=BookingWindowExercise test。
 * 初始模板应有失败项。实现 BookingWindow.allows，变更审批后同步 BookingRules，保留这些断言。
 */
class BookingWindowExercise {

    // 与应用清单共享输入，JUnit 仍直接断言学员代码的实际返回值。
    static Stream<Arguments> examples() {
        return BookingWindowSelfTest.EXAMPLES.stream()
                .map(example -> Arguments.of(example.title(), example.start(), example.expected()));
    }

    @ParameterizedTest(name = "{0}，开始时间 {1}，期望 {2}")
    @MethodSource("examples")
    void checkStart(String example, LocalDateTime start, boolean expected) {
        assertThat(BookingWindow.allows(NOW, start)).as(example).isEqualTo(expected);
    }

    @Test
    void bothAvailabilityAndCreationMustRejectFirstOutsideDay() {
        var zone = ZoneId.of("Asia/Shanghai");
        var clock = Clock.fixed(NOW.atZone(zone).toInstant(), zone);
        var schedule = new ReservationService(clock).schedule(1);
        var late = new TimeSlot(NOW.toLocalDate().plusDays(BookingRules.MAX_DAYS_AHEAD + 1L),
                LocalTime.of(9, 0), LocalTime.of(10, 0));
        var booking = new ReservationService.Booking("r1", "alice", "S001", late);

        assertThatThrownBy(() -> schedule.available(late)).isInstanceOf(BookingException.class)
                .hasMessage("OUTSIDE_BOOKING_WINDOW");
        assertThatThrownBy(() -> schedule.create(booking)).isInstanceOf(BookingException.class)
                .hasMessage("OUTSIDE_BOOKING_WINDOW");
    }
}
