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
import com.devarena.integration.service.StudyRoomService;
import com.devarena.integration.service.StudyRoomService.Creation;
import com.devarena.scenario.model.Scenario;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RetryCreateExecutorTest {

    private final StudyRoomService rooms = mock(StudyRoomService.class);
    private final List<Create> requests = new ArrayList<>();
    private Reservation booking;
    private int cancellations;

    private IncidentReport run(int duplicateAt, boolean bindingChanged) {
        var slot = new Slot("2030-06-02", "09:00", "10:00");
        var plan = new Plan(Action.RETRY_CREATE, 3, null, null,
                List.of(Evidence.REQUEST_RECEIPTS, Evidence.RESERVATION_STATE, Evidence.CLEANUP), "只创建一次");
        var incident = new Incident("retry-three", new Brief("连续提交", Scenario.Difficulty.BEGINNER,
                "顾客又点了两次", "核对回执"), List.of("SELECT_SEAT", "CREATE", "REPLAY_CREATE",
                "QUERY_CONFIRMED", "CANCEL", "QUERY_CANCELLED", "RELEASE"), plan);
        var baseline = new IncidentReport.Baseline("e199090c-0602-46b3-827b-c7379f8e90dc",
                7, "1.0.0", "study-room", 2, "0.5.3");
        var context = new IncidentExecutor.Context(42, incident, 2, baseline, slot);
        when(rooms.available(42, 7, slot.date(), slot.startTime(), slot.endTime())).thenAnswer(call ->
                new Availability(42, slot.date(), slot.startTime(), slot.endTime(),
                        booking == null || booking.status() == Status.CANCELLED ? List.of("A1") : List.of()));
        when(rooms.create(eq(42L), eq(7), any(Create.class))).thenAnswer(call -> {
            if (bindingChanged && requests.size() == 2) {
                throw new ApiException(HttpStatus.CONFLICT, "INTEGRATION_VERSION_CONFLICT", "接入版本已变更");
            }
            Create request = call.getArgument(2);
            requests.add(request);
            if (booking == null) {
                booking = row(request, Status.CONFIRMED);
                return new Creation(true, booking);
            }
            return new Creation(requests.size() == duplicateAt, booking);
        });
        when(rooms.get(eq(42L), eq(7), eq("R1"), any(String.class))).thenAnswer(call -> {
            if (bindingChanged) {
                throw new ApiException(HttpStatus.CONFLICT, "INTEGRATION_VERSION_CONFLICT", "接入版本已变更");
            }
            return booking;
        });
        when(rooms.cancel(eq(42L), eq(7), eq("R1"), any(String.class))).thenAnswer(call -> {
            cancellations++;
            booking = row(requests.getFirst(), Status.CANCELLED);
            return booking;
        });
        return new RetryCreateExecutor(rooms).execute(context);
    }

    private Reservation row(Create request, Status status) {
        return new Reservation(42, "R1", request.requestId(), request.customerId(), request.seatId(),
                request.date(), request.startTime(), request.endTime(), status);
    }

    @Test
    void aThreeSubmissionPlanMustConfirmBothReplays() {
        var report = run(0, false);
        assertThat(report.status()).isEqualTo(IncidentReport.Status.PASSED);
        assertThat(report.hasCompleteEvidence()).isTrue();
        assertThat(report.attempts()).extracting(IncidentReport.Attempt::httpStatus).containsExactly(201, 200, 200);
        assertThat(requests).hasSize(3).containsOnly(requests.getFirst());
        assertThat(cancellations).isOne();
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 3})
    void duplicateCreationOnEitherRetryStopsRemainingSubmissions(int attempt) {
        var report = run(attempt, false);
        assertThat(report.status()).isEqualTo(IncidentReport.Status.FAILED);
        assertThat(report.code()).isEqualTo("DUPLICATE_CREATION");
        assertThat(requests).hasSize(attempt);
        assertThat(report.attempts()).hasSize(attempt);
        assertThat(report.cleanup().status()).isEqualTo(CleanupStatus.VERIFIED);
        assertThat(cancellations).isOne();
    }

    @Test
    void aBlockedThirdSubmissionDoesNotEraseThePreviousVerifiedRetryOrInventAReceipt() {
        var report = run(0, true);
        assertThat(report.status()).isEqualTo(IncidentReport.Status.BLOCKED);
        assertThat(report.code()).isEqualTo("INTEGRATION_VERSION_CONFLICT");
        assertThat(report.triggered()).isTrue();
        assertThat(report.attempts()).extracting(IncidentReport.Attempt::httpStatus).containsExactly(201, 200);
        assertThat(report.hasCompleteEvidence()).isTrue();
        assertThat(report.cleanup().status()).isEqualTo(CleanupStatus.REVIEW_REQUIRED);
        assertThat(cancellations).isZero();
    }
}
