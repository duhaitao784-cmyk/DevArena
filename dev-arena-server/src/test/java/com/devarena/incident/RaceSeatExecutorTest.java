package com.devarena.incident;

import java.util.ArrayList;
import java.util.List;

import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.common.exception.ApiException;
import com.devarena.incident.IncidentCatalog.Action;
import com.devarena.incident.IncidentCatalog.Brief;
import com.devarena.incident.IncidentCatalog.Evidence;
import com.devarena.incident.IncidentCatalog.Incident;
import com.devarena.incident.IncidentCatalog.Plan;
import com.devarena.integration.model.StudyRoom.Availability;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.model.StudyRoom.Reservation;
import com.devarena.integration.model.StudyRoom.Status;
import com.devarena.integration.service.IntegrationService;
import com.devarena.integration.service.LearnerHttpClient;
import com.devarena.integration.service.StudyRoomService;
import com.devarena.integration.service.StudyRoomService.ConcurrentCreation;
import com.devarena.scenario.model.Scenario;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RaceSeatExecutorTest {

    private record Window(long start, long response) {
    }

    private final StudyRoomService rooms = mock(StudyRoomService.class);
    private final Slot slot = new Slot("2030-06-02", "09:00", "10:00");
    private Reservation booking;
    private boolean seatRemainsAvailable;
    private int cancellations;

    private IncidentReport run(Window... windows) {
        var plan = new Plan(Action.RACE_SEAT, null, windows.length, null, List.of(Evidence.REQUEST_RECEIPTS,
                Evidence.RESERVATION_STATE, Evidence.CLEANUP, Evidence.CONCURRENT_WINDOW, Evidence.SEAT_AVAILABILITY),
                "恰好一位顾客订到座位");
        var incident = new Incident("custom-race", new Brief("同时选座", Scenario.Difficulty.INTERMEDIATE,
                "多人同时选中", "核实实际归属"), List.of("SELECT_SEAT", "CREATE", "QUERY_CONFIRMED", "HIDE_OCCUPIED",
                "REJECT_OVERLAP", "CANCEL", "QUERY_CANCELLED", "RELEASE"), plan);
        var baseline = new IncidentReport.Baseline("e199090c-0602-46b3-827b-c7379f8e90dc",
                6, "1.0.0", "study-room", 2, "0.5.3");
        var context = new IncidentExecutor.Context(42, incident, 3, baseline, slot);
        when(rooms.available(42, 6, slot.date(), slot.startTime(), slot.endTime())).thenAnswer(call ->
                new Availability(42, slot.date(), slot.startTime(), slot.endTime(),
                        booking == null || booking.status() == Status.CANCELLED || seatRemainsAvailable
                                ? List.of("A1") : List.of()));
        when(rooms.createTogether(eq(42L), eq(6), anyList())).thenAnswer(call -> {
            List<Create> requests = call.getArgument(2);
            assertThat(requests).hasSize(windows.length);
            assertThat(requests).extracting(Create::customerId).doesNotHaveDuplicates();
            assertThat(requests).extracting(Create::requestId).doesNotHaveDuplicates();
            assertThat(requests).extracting(Create::seatId).containsOnly("A1");
            var results = new ArrayList<ConcurrentCreation>();
            for (int i = 0; i < requests.size(); i++) {
                var r = requests.get(i);
                boolean won = i == requests.size() - 1;
                if (won) {
                    booking = new Reservation(42, "R1", r.requestId(), r.customerId(), r.seatId(),
                            r.date(), r.startTime(), r.endTime(), Status.CONFIRMED);
                }
                results.add(new ConcurrentCreation(r, won ? 201 : 409, won ? "CREATED" : "SEAT_CONFLICT",
                        won ? booking : null, windows[i].start(), windows[i].response(), 0L));
            }
            return results;
        });
        when(rooms.get(eq(42L), eq(6), eq("R1"), any(String.class))).thenAnswer(call -> booking);
        when(rooms.cancel(eq(42L), eq(6), eq("R1"), any(String.class))).thenAnswer(call -> {
            cancellations++;
            booking = new Reservation(42, "R1", booking.requestId(), booking.customerId(), booking.seatId(),
                    booking.date(), booking.startTime(), booking.endTime(), Status.CANCELLED);
            return booking;
        });
        var report = new RaceSeatExecutor(rooms).execute(context);
        assertThat(report.hasCompleteEvidence()).isTrue();
        assertThat(report.cleanup().status()).isEqualTo(CleanupStatus.VERIFIED);
        assertThat(cancellations).isOne();
        return report;
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 3, 4})
    void usesAllParticipantsAndKeepsEvenASubMillisecondIntersection(int n) {
        var windows = new Window[n];
        for (int i = 0; i < n; i++) {
            windows[i] = new Window(i * 1000L, 3001L + i * 1000L);
        }
        var report = run(windows);
        assertThat(report.status()).isEqualTo(IncidentReport.Status.PASSED);
        assertThat(report.triggered()).isTrue();
        assertThat(report.race().participants()).isEqualTo(n);
        assertThat(report.race().winnerNumber()).isEqualTo(n);
        assertThat(report.race().overlapNanos()).isEqualTo(3001L - (n - 1) * 1000L);
        assertThat(report.queriedReservation().customerId()).isEqualTo(report.customerId());
        assertThat(report.attempts().getLast().participant().requestId()).isEqualTo(report.requestId());
    }

    @ParameterizedTest
    @ValueSource(longs = {10, 11, 100})
    void sequentialRequestsOrTouchingIntervalsCannotPass(long nextStart) {
        var report = run(new Window(1, 10), new Window(nextStart, nextStart + 20));
        assertThat(report.triggered()).isFalse();
        assertThat(report.status()).isEqualTo(IncidentReport.Status.BLOCKED);
        assertThat(report.code()).isEqualTo("NO_CONCURRENT_WINDOW");
        assertThat(report.race().overlapNanos()).isZero();
    }

    @Test
    void overlappingNeighborsDoNotProveThatAllThreeWereInFlightTogether() {
        var report = run(new Window(1, 10), new Window(5, 20), new Window(12, 25));
        assertThat(report.triggered()).isFalse();
        assertThat(report.code()).isEqualTo("NO_CONCURRENT_WINDOW");
    }

    @Test
    void refusesMismatchedTargetsAndDuplicateIdentitiesBeforeContactingTheApplication() {
        var integrations = mock(IntegrationService.class);
        var client = mock(LearnerHttpClient.class);
        var service = new StudyRoomService(integrations, client);
        var first = new Create("A", "alice", "S1", slot.date(), "09:00", "10:00");
        for (var other : List.of(
                new Create("A", "bob", "S1", slot.date(), "09:00", "10:00"),
                new Create("B", "alice", "S1", slot.date(), "09:00", "10:00"),
                new Create("B", "bob", "S2", slot.date(), "09:00", "10:00"),
                new Create("B", "bob", "S1", "2030-06-03", "09:00", "10:00"),
                new Create("B", "bob", "S1", slot.date(), "09:00", "11:00"))) {
            assertThatThrownBy(() -> service.createTogether(42, 6, List.of(first, other)))
                    .isInstanceOf(ApiException.class);
        }
        verifyNoInteractions(integrations, client);
    }

    @Test
    void aWinnerWhoseSeatIsStillAvailableCannotPass() {
        seatRemainsAvailable = true;
        var report = run(new Window(1, 10), new Window(5, 20));
        assertThat(report.triggered()).isTrue();
        assertThat(report.status()).isEqualTo(IncidentReport.Status.FAILED);
        assertThat(report.code()).isEqualTo("SEAT_STILL_AVAILABLE");
    }
}
