package com.devarena.studyroom;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT;

record TimeSlot(LocalDate date, LocalTime start, LocalTime end) {

    TimeSlot {
        if (!start.isBefore(end)) {
            throw BookingException.invalidRequest();
        }
    }

    LocalDateTime startsAt() {
        return date.atTime(start);
    }

    void checkBookable(LocalDateTime now) {
        if (!BookingWindow.allows(now, startsAt())) {
            throw new BookingException(UNPROCESSABLE_CONTENT, "OUTSIDE_BOOKING_WINDOW");
        }
        if (start.isBefore(LocalTime.of(8, 0)) || end.isAfter(LocalTime.of(23, 0))) {
            throw new BookingException(UNPROCESSABLE_CONTENT, "OUTSIDE_BUSINESS_HOURS");
        }
    }

    // 09:00 至 10:00 与 10:00 至 11:00 可以相邻。
    boolean overlaps(TimeSlot other) {
        return date.equals(other.date) && start.isBefore(other.end) && other.start.isBefore(end);
    }
}
