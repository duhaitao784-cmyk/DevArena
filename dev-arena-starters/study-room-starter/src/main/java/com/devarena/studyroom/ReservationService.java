package com.devarena.studyroom;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.springframework.stereotype.Service;

import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT;

@Service
class ReservationService {

    record Booking(String requestId, String customerId, String seatId, TimeSlot slot) {
    }

    record Reservation(String id, Booking booking, boolean cancelled) {
    }

    record Creation(Reservation reservation, boolean created) {
    }

    private static final List<String> SEATS = IntStream.rangeClosed(1, 120)
            .mapToObj(i -> String.format(Locale.ROOT, "S%03d", i)).toList();

    private final Clock clock;
    private final Map<Long, Schedule> projects = new ConcurrentHashMap<>();

    ReservationService(Clock clock) {
        this.clock = clock;
    }

    Schedule schedule(long projectId) {
        return projects.computeIfAbsent(projectId, ignored -> new Schedule());
    }

    /** 只给启动自测使用。新日程表不进入 projects，业务接口无法写入样本。 */
    Schedule isolatedSchedule(Reservation confirmed) {
        var schedule = new Schedule();
        schedule.record(confirmed);
        return schedule;
    }

    /** 每个训练项目有独立的日程表。查冲突和写入预约必须在同一把锁内完成。 */
    final class Schedule {

        private final Map<String, Reservation> reservations = new HashMap<>();
        private final Map<String, String> requestIds = new HashMap<>();

        synchronized List<String> available(TimeSlot slot) {
            slot.checkBookable(LocalDateTime.now(clock));
            var occupied = reservations.values().stream()
                    .filter(r -> !r.cancelled && r.booking.slot.overlaps(slot))
                    .map(r -> r.booking.seatId).collect(Collectors.toSet());
            return SEATS.stream().filter(seat -> !occupied.contains(seat)).toList();
        }

        synchronized Creation create(Booking booking) {
            // 先处理重放。即使已取消或预约时段已过，原请求也应返回同一预约的当前状态。
            String savedId = requestIds.get(booking.requestId);
            if (savedId != null) {
                var saved = reservations.get(savedId);
                if (!saved.booking.equals(booking)) {
                    throw new BookingException(CONFLICT, "REQUEST_ID_CONFLICT");
                }
                return new Creation(saved, false);
            }

            booking.slot.checkBookable(LocalDateTime.now(clock));
            if (!SEATS.contains(booking.seatId)) {
                throw new BookingException(NOT_FOUND, "SEAT_NOT_FOUND");
            }
            for (var existing : reservations.values()) {
                if (!existing.cancelled && existing.booking.seatId.equals(booking.seatId)
                        && existing.booking.slot.overlaps(booking.slot)) {
                    throw new BookingException(CONFLICT, "SEAT_CONFLICT");
                }
            }
            var created = new Reservation(UUID.randomUUID().toString(), booking, false);
            record(created);
            return new Creation(created, true);
        }

        private void record(Reservation reservation) {
            reservations.put(reservation.id, reservation);
            requestIds.put(reservation.booking.requestId, reservation.id);
        }

        synchronized Reservation find(String id, String customerId) {
            var reservation = reservations.get(id);
            if (reservation == null || !reservation.booking.customerId.equals(customerId)) {
                throw new BookingException(NOT_FOUND, "RESERVATION_NOT_FOUND");
            }
            return reservation;
        }

        synchronized Reservation cancel(String id, String customerId) {
            var current = find(id, customerId);
            if (current.cancelled) {
                return current;
            }
            // 模板采用提前 30 分钟的可协商偏好。
            if (LocalDateTime.now(clock).isAfter(current.booking.slot.startsAt().minusMinutes(30))) {
                throw new BookingException(UNPROCESSABLE_CONTENT, "CANCELLATION_TOO_LATE");
            }
            var cancelled = new Reservation(id, current.booking, true);
            reservations.put(id, cancelled);
            return cancelled;
        }
    }
}
