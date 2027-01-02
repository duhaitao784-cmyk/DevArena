package com.devarena.clienttask;

import java.util.List;

import com.devarena.acceptance.AcceptanceReport.Check;
import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.acceptance.AcceptanceReport.Status;
import com.devarena.acceptance.StudyRoomPlan;
import com.devarena.clienttask.DeliveryReceipt.Inspection;
import com.devarena.common.exception.ApiException;
import com.devarena.integration.model.StudyRoom;
import com.devarena.integration.model.StudyRoom.Availability;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.model.StudyRoom.Reservation;
import com.devarena.integration.service.StudyRoomService;
import com.devarena.integration.service.StudyRoomService.Creation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;

import static com.devarena.clienttask.RegressionInspection.verdict;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class RegressionInspectionTest {

    private static final String RUN = "ec80fd9d-e4d7-4c10-8142-2ccdc851b40c";
    private static final String CUSTOMER = "practice-" + RUN;
    private static final Slot LAST = new Slot("2030-06-04", "09:00", "10:00");
    private static final Slot OUTSIDE = new Slot("2030-06-05", "09:00", "10:00");
    private static final StudyRoomPlan PLAN = new StudyRoomPlan(LAST, OUTSIDE, null, null, null, null, null, null);
    private final StudyRoomService rooms = mock(StudyRoomService.class);

    @ParameterizedTest
    @CsvSource({"PASSED, PASSED", "FAILED, FAILED", "ERROR, BLOCKED", ", BLOCKED"})
    void oldOrdersUseOnlyTheSuppliedSample(String sample, Status expected) {
        var result = RegressionInspection.execute(rooms, 42, 7, RUN, PLAN, "OLD_ORDER", sample);
        assertThat(result.checks()).isEmpty();
        assertThat(result.cleanup().status()).isEqualTo(CleanupStatus.NOT_NEEDED);
        assertThat(verdict("OLD_ORDER", result)).isEqualTo(expected);
        verifyNoInteractions(rooms);
    }

    @Test
    void onlyTheSelectedQueryRunsAndUnrelatedSamplesAreIgnored() {
        var slot = OUTSIDE;
        when(rooms.available(42, 7, slot.date(), slot.startTime(), slot.endTime())).thenReturn(free(slot));
        var result = run("OUTSIDE_QUERY");
        assertThat(result.existingOrder()).isNull();
        assertThat(result.checks()).extracting(Check::id).containsExactly("OUTSIDE_QUERY");
        assertThat(verdict("OUTSIDE_QUERY", result)).isEqualTo(Status.FAILED);
        verify(rooms).available(42, 7, slot.date(), slot.startTime(), slot.endTime());
        verifyNoMoreInteractions(rooms);
    }

    @Test
    void failedPrerequisiteBlocksTheExerciseInsteadOfFailingASkippedTarget() {
        when(rooms.available(42, 7, LAST.date(), LAST.startTime(), LAST.endTime())).thenThrow(
                new ApiException(HttpStatus.BAD_GATEWAY, "INVALID_APPLICATION_RESPONSE", "响应错误"));
        var result = run("CHECK_SAVED");
        assertThat(result.checks()).extracting(Check::id)
                .containsExactly("LAST_QUERY", "LAST_CREATE", "LAST_REPLAY", "OUTSIDE_CREATE", "CHECK_SAVED");
        assertThat(result.checks()).extracting(Check::status)
                .containsExactly(Status.FAILED, Status.SKIPPED, Status.SKIPPED, Status.SKIPPED, Status.SKIPPED);
        assertThat(verdict("CHECK_SAVED", result)).isEqualTo(Status.BLOCKED);
        verify(rooms).available(42, 7, LAST.date(), LAST.startTime(), LAST.endTime());
        verifyNoMoreInteractions(rooms);
    }

    @Test
    void replayUsesOnePracticeRequestAndReleasesTheSeat() {
        var request = allowBooking("last", LAST);
        var result = run("LAST_REPLAY");
        assertThat(result.checks()).extracting(Check::id).containsExactly("LAST_QUERY", "LAST_CREATE", "LAST_REPLAY");
        assertThat(result.cleanup().status()).isEqualTo(CleanupStatus.VERIFIED);
        assertThat(verdict("LAST_REPLAY", result)).isEqualTo(Status.PASSED);
        verify(rooms, times(2)).create(42, 7, request);
        verify(rooms).cancel(42, 7, "R1", CUSTOMER);
    }

    @Test
    void unexpectedOutsideBookingIsCancelledWithoutMakingAnInsideBooking() {
        var request = allowBooking("outside", OUTSIDE);
        var result = run("OUTSIDE_CREATE");
        assertThat(result.checks()).extracting(Check::id).containsExactly("LAST_QUERY", "OUTSIDE_CREATE");
        assertThat(result.cleanup().status()).isEqualTo(CleanupStatus.VERIFIED);
        assertThat(verdict("OUTSIDE_CREATE", result)).isEqualTo(Status.FAILED);
        verify(rooms).create(42, 7, request);
        verify(rooms).cancel(42, 7, "R1", CUSTOMER);
    }

    @Test
    void successfulTargetWithUnverifiedCleanupRemainsBlocked() {
        allowBooking("last", LAST);
        when(rooms.cancel(42, 7, "R1", CUSTOMER)).thenThrow(
                new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DATABASE_UNAVAILABLE", "服务不可用"));
        var result = run("LAST_CREATE");
        assertThat(result.checks().getLast().status()).isEqualTo(Status.PASSED);
        assertThat(result.cleanup().status()).isEqualTo(CleanupStatus.REVIEW_REQUIRED);
        assertThat(verdict("LAST_CREATE", result)).isEqualTo(Status.BLOCKED);
    }

    @Test
    void unknownCheckCannotTriggerRequests() {
        assertThatIllegalArgumentException().isThrownBy(() -> run("INVENTED"));
        verifyNoInteractions(rooms);
    }

    private Inspection run(String id) {
        return RegressionInspection.execute(rooms, 42, 7, RUN, PLAN, id, "ERROR");
    }

    private static Availability free(Slot slot) {
        return new Availability(42, slot.date(), slot.startTime(), slot.endTime(), List.of("A1"));
    }

    private Create allowBooking(String name, Slot slot) {
        when(rooms.available(42, 7, LAST.date(), LAST.startTime(), LAST.endTime())).thenReturn(free(LAST));
        var request = new Create(CUSTOMER + "-" + name, CUSTOMER, "A1", slot.date(), slot.startTime(), slot.endTime());
        var confirmed = booking(request, StudyRoom.Status.CONFIRMED);
        var cancelled = booking(request, StudyRoom.Status.CANCELLED);
        when(rooms.create(42, 7, request)).thenReturn(new Creation(true, confirmed), new Creation(false, confirmed));
        when(rooms.get(42, 7, "R1", CUSTOMER)).thenReturn(confirmed, cancelled);
        when(rooms.cancel(42, 7, "R1", CUSTOMER)).thenReturn(cancelled);
        return request;
    }

    private static Reservation booking(Create request, StudyRoom.Status status) {
        return new Reservation(42, "R1", request.requestId(), request.customerId(), request.seatId(),
                request.date(), request.startTime(), request.endTime(), status);
    }
}
