package com.devarena.studyroom;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.devarena.studyroom.ReservationService.Booking;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReservationServiceTest {

    private final ZoneId zone = ZoneId.of("Asia/Shanghai");
    private final LocalDateTime now = LocalDateTime.parse("2030-06-01T08:30");
    private final Clock clock = Clock.fixed(now.atZone(zone).toInstant(), zone);
    private final ReservationService service = new ReservationService(clock);
    private final ReservationService.Schedule room = service.schedule(42);
    private final Booking alice = new Booking("a", "alice", "S001", slot("09:00", "10:00"));

    private TimeSlot slot(String start, String end) {
        return new TimeSlot(now.toLocalDate(), LocalTime.parse(start), LocalTime.parse(end));
    }

    @Test
    void savedOrdersCanBeReplayedWithoutSeedingTheRealSchedule() {
        var confirmed = new ReservationService.Reservation("old-order", alice, false);
        var isolated = service.isolatedSchedule(confirmed);
        assertThat(isolated.find(confirmed.id(), alice.customerId())).isEqualTo(confirmed);
        assertThat(isolated.create(alice).created()).isFalse();
        assertThat(room.available(alice.slot())).contains("S001");
        assertThatThrownBy(() -> room.find(confirmed.id(), alice.customerId())).hasMessage("RESERVATION_NOT_FOUND");
        assertThat(room.create(alice).created()).isTrue();
        assertThat(BookingWindowSelfTest.preservesOrder(30)).isTrue();
    }

    @Test
    void partialOverlapBlocksBothSearchAndBookingButAdjacentSlotsRemainFree() {
        var reservation = room.create(alice).reservation();
        var overlap = slot("09:30", "10:30");
        var bob = new Booking("b", "bob", "S001", overlap);
        assertThat(room.available(overlap)).hasSize(119).doesNotContain("S001");
        assertThatThrownBy(() -> room.create(bob)).hasMessage("SEAT_CONFLICT");
        assertThat(room.available(slot("10:00", "11:00"))).contains("S001");

        // 正好提前 30 分钟可取消。之前失败的请求未占用请求号。
        room.cancel(reservation.id(), "alice");
        assertThat(room.available(overlap)).hasSize(120).contains("S001");
        assertThat(room.create(bob).created()).isTrue();
    }

    @Test
    void cancellationNoticeIsIndependentOfBookingWindow() {
        var early = new Booking("e", "alice", "S001", slot("08:59", "10:00"));
        String id = room.create(early).reservation().id();
        assertThatThrownBy(() -> room.cancel(id, "alice")).hasMessage("CANCELLATION_TOO_LATE");
        assertThat(room.find(id, "alice").cancelled()).isFalse();
    }

    @Test
    void sameRequestNumberWithDifferentContentsCannotReplaceABooking() {
        var id = room.create(alice).reservation().id();
        var different = new Booking("a", "alice", "S002", alice.slot());
        assertThatThrownBy(() -> room.create(different)).hasMessage("REQUEST_ID_CONFLICT");
        assertThat(room.find(id, "alice").booking()).isEqualTo(alice);
    }

    @Test
    void onlyOneCustomerCanWinTheSameSeat() throws Exception {
        var threads = Executors.newFixedThreadPool(2);
        var start = new CyclicBarrier(2);
        try {
            var results = List.of("a", "b").stream().map(customer -> threads.submit(() -> {
                start.await(3, TimeUnit.SECONDS);
                try {
                    room.create(new Booking(customer, customer, "S002", alice.slot()));
                    return "CONFIRMED";
                } catch (BookingException e) {
                    return e.getMessage();
                }
            })).toList();
            assertThat(List.of(results.get(0).get(5, TimeUnit.SECONDS), results.get(1).get(5, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("CONFIRMED", "SEAT_CONFLICT");
            assertThat(room.available(alice.slot())).doesNotContain("S002");
        } finally {
            threads.shutdownNow();
        }
    }
}
