package com.devarena.studyroom;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 练习自测。用 IDEA 运行本类，或显式执行 mvn -Dtest=BookingWindowExercise test。
 * 初始模板应有失败项。只修改 BookingWindow.allows，保留这些断言。
 */
class BookingWindowExercise {

    private static final LocalDateTime NOW = LocalDateTime.parse("2030-12-29T10:30");

    @ParameterizedTest(name = "{0}，开始时间 {1}，期望 {2}")
    @CsvSource({
            "昨天,           2030-12-28T11:00, false",
            "今天已经过去,    2030-12-29T10:29, false",
            "正好现在,        2030-12-29T10:30, true",
            "今天晚些时候,    2030-12-29T11:00, true",
            "明天,           2030-12-30T08:00, true",
            "跨年后的第七天,  2031-01-05T21:00, true",
            "第八天一早,      2031-01-06T08:00, false"
    })
    void checkStart(String example, LocalDateTime start, boolean expected) {
        assertThat(BookingWindow.allows(NOW, start)).as(example).isEqualTo(expected);
    }

    @Test
    void bothAvailabilityAndCreationMustRejectDayEight() {
        var zone = ZoneId.of("Asia/Shanghai");
        var clock = Clock.fixed(NOW.atZone(zone).toInstant(), zone);
        var schedule = new ReservationService(clock).schedule(1);
        var late = new TimeSlot(NOW.toLocalDate().plusDays(8), LocalTime.of(9, 0), LocalTime.of(10, 0));
        var booking = new ReservationService.Booking("r1", "alice", "S001", late);

        assertThatThrownBy(() -> schedule.available(late)).isInstanceOf(BookingException.class)
                .hasMessage("OUTSIDE_BOOKING_WINDOW");
        assertThatThrownBy(() -> schedule.create(booking)).isInstanceOf(BookingException.class)
                .hasMessage("OUTSIDE_BOOKING_WINDOW");
    }
}
