package com.devarena.incident;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import com.devarena.acceptance.AcceptanceReport.Cleanup;
import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.TrialBookings;
import com.devarena.common.exception.ApiException;
import com.devarena.incident.IncidentExecutor.Context;
import com.devarena.incident.IncidentReport.Attempt;
import com.devarena.incident.IncidentReport.Status;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.model.StudyRoom.Reservation;
import com.devarena.integration.service.NotificationSimulator;
import com.devarena.integration.service.StudyRoomService;
import com.devarena.integration.service.StudyRoomService.BusinessRejection;
import com.devarena.integration.service.StudyRoomService.Creation;
import com.devarena.integration.service.StudyRoomService.UnconfirmedCreation;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;

/** 每轮独立选座、回查和清理。不同题目只实现各自的提交方式和判定规则。 */
abstract class StudyRoomIncidentRun {

    record Outcome(Status status, String code, String message) {
    }

    final Context context;
    final TrialBookings bookings;
    final String runId = UUID.randomUUID().toString();
    final List<Attempt> attempts = new ArrayList<>();
    final int planned;
    String seat;
    String customerId;
    String requestId;
    Boolean occupied;
    SeatRaceEvidence race;
    NotificationEvidence notification;

    private final StudyRoomService rooms;
    private final long start = System.nanoTime();
    private Reservation queried;

    StudyRoomIncidentRun(Context context, StudyRoomService rooms, int planned) {
        this.context = context;
        this.rooms = rooms;
        this.planned = planned;
        bookings = new TrialBookings(rooms, context.projectId(), context.baseline().integrationVersion());
    }

    abstract Outcome submitAndVerify();

    abstract boolean triggered();

    final IncidentReport execute() {
        var startedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var incident = context.incident();
        Outcome outcome;
        Cleanup cleanup;
        try {
            var available = availableSeats();
            if (available.isEmpty()) {
                outcome = new Outcome(Status.BLOCKED, "NO_AVAILABLE_SEAT", "演练时段没有可用座位，未提交预约");
            } else {
                seat = available.getFirst();
                checkTime();
                outcome = submitAndVerify();
            }
        } catch (BusinessRejection ex) {
            outcome = new Outcome(triggered() ? Status.FAILED : Status.BLOCKED, ex.error().code(), ex.getMessage());
        } catch (UnconfirmedCreation ex) {
            outcome = new Outcome(Status.BLOCKED, ex.error().code(),
                    "无法确认提交结果，已停止后续提交。请按原请求编号核对学员应用");
        } catch (ApiException ex) {
            boolean invalid = triggered() && "INVALID_APPLICATION_RESPONSE".equals(ex.error().code());
            outcome = new Outcome(invalid ? Status.FAILED : Status.BLOCKED, ex.error().code(), ex.getMessage());
        } catch (DataAccessException ex) {
            outcome = new Outcome(Status.BLOCKED, "DATABASE_UNAVAILABLE", "暂时无法核对项目或接入状态");
        } finally {
            cleanup = bookings.cleanup(context.slot(), seat);
        }
        if (outcome.status() == Status.PASSED && cleanup.status() != CleanupStatus.VERIFIED) {
            outcome = new Outcome(Status.BLOCKED, "CLEANUP_REQUIRED", "业务检查通过，但预约清理或座位恢复仍需复核");
        }
        return new IncidentReport(runId, context.projectId(), incident.id(), incident.brief().title(),
                context.catalogRevision(), context.baseline(), startedAt, elapsed(start), outcome.status(),
                outcome.code(), outcome.message(), triggered(), context.slot(), seat, customerId, requestId,
                planned, attempts, queried, occupied, cleanup, race, notification);
    }

    final Creation submit(Create request, NotificationSimulator.Session notificationSession) {
        checkTime();
        int number = attempts.size() + 1;
        long before = System.nanoTime();
        try {
            var result = bookings.create(request, notificationSession);
            attempts.add(new Attempt(number, result.created() ? 201 : 200,
                    result.created() ? "CREATED" : "REPLAYED", result.reservation(), elapsed(before)));
            return result;
        } catch (BusinessRejection ex) {
            attempts.add(new Attempt(number, ex.status().value(), ex.error().code(), null, elapsed(before)));
            throw ex;
        } catch (UnconfirmedCreation ex) {
            attempts.add(new Attempt(number, null, ex.error().code(), null, elapsed(before)));
            throw ex;
        }
    }

    final Outcome verifyReservation(Reservation expected, String code, String message) {
        checkTime();
        queried = bookings.query(expected);
        if (!expected.equals(queried)) {
            return new Outcome(Status.FAILED, "RESERVATION_MISMATCH", "回查的预约与提交回执不一致");
        }
        occupied = !availableSeats().contains(seat);
        if (!occupied) {
            return new Outcome(Status.FAILED, "SEAT_STILL_AVAILABLE", "已确认的预约未占用原时段的座位");
        }
        return new Outcome(Status.PASSED, code, message);
    }

    final List<String> availableSeats() {
        checkTime();
        var slot = context.slot();
        return rooms.available(context.projectId(), context.baseline().integrationVersion(),
                slot.date(), slot.startTime(), slot.endTime()).availableSeatIds();
    }

    final void checkTime() {
        if (System.nanoTime() - start >= TimeUnit.SECONDS.toNanos(30)) {
            throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "INCIDENT_TIMEOUT", "演练达到时间上限，停止新请求并清理");
        }
    }

    static long elapsed(long since) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - since);
    }
}
