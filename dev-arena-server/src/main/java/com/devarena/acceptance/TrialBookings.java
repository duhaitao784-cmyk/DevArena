package com.devarena.acceptance;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.devarena.acceptance.AcceptanceReport.Cleanup;
import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Pending;
import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.common.exception.ApiException;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.model.StudyRoom.Reservation;
import com.devarena.integration.model.StudyRoom.Status;
import com.devarena.integration.service.NotificationSimulator;
import com.devarena.integration.service.StudyRoomService;
import com.devarena.integration.service.StudyRoomService.ConcurrentCreation;
import com.devarena.integration.service.StudyRoomService.Creation;
import com.devarena.integration.service.StudyRoomService.UnconfirmedCreation;
import org.springframework.dao.DataAccessException;

/** 每轮一份。仅将本轮收到 201 且通过协议校验的预约纳入清理范围。 */
public final class TrialBookings {

    private final StudyRoomService rooms;
    private final long project;
    private final int version;
    private final Set<Reservation> created = new LinkedHashSet<>();
    private final Set<Reservation> cancelAttempted = new HashSet<>();
    private final List<Pending> pending = new ArrayList<>();

    public TrialBookings(StudyRoomService rooms, long project, int version) {
        this.rooms = rooms;
        this.project = project;
        this.version = version;
    }

    public Creation create(Create request) {
        return create(request, null);
    }

    public Creation create(Create request, NotificationSimulator.Session notification) {
        try {
            var result = notification == null ? rooms.create(project, version, request)
                    : rooms.create(project, version, request, notification);
            remember(request, result.created(), result.reservation());
            return result;
        } catch (UnconfirmedCreation ex) {
            uncertain(request, null, ex.error().code());
            throw ex;
        }
    }

    /** 只在并发请求全部返回或超时后，由当前线程登记本轮的清理范围。 */
    public List<ConcurrentCreation> createTogether(List<Create> requests) {
        var results = rooms.createTogether(project, version, requests);
        for (var result : results) {
            if (result.reservation() != null) {
                remember(result.request(), result.httpStatus() == 201, result.reservation());
            } else if (result.httpStatus() == null && result.startedNanos() != null) {
                uncertain(result.request(), null, result.code());
            }
        }
        return results;
    }

    private void remember(Create request, boolean owned, Reservation reservation) {
        if (owned) {
            created.add(reservation);
        } else if (created.stream().noneMatch(row -> row.reservationId().equals(reservation.reservationId())
                && row.requestId().equals(request.requestId()))) {
            // 未收到过对应的 201，不能把 200 重放指向的未知预约当作本轮新建的预约。
            uncertain(request, reservation.reservationId(), "UNEXPECTED_REPLAY");
        }
    }

    private void uncertain(Create request, String reservationId, String code) {
        pending.add(new Pending(request.customerId(), request.requestId(), reservationId,
                new Slot(request.date(), request.startTime(), request.endTime()), code));
    }

    public Reservation query(Reservation row) {
        return rooms.get(project, version, row.reservationId(), row.customerId());
    }

    Reservation cancel(Reservation row) {
        cancelAttempted.add(row);
        return rooms.cancel(project, version, row.reservationId(), row.customerId());
    }

    static Reservation cancelled(Reservation row) {
        return new Reservation(row.projectId(), row.reservationId(), row.requestId(), row.customerId(),
                row.seatId(), row.date(), row.startTime(), row.endTime(), Status.CANCELLED);
    }

    public Cleanup cleanup(Slot candidate, String seat) {
        int verified = 0;
        for (var row : created) {
            String reason;
            try {
                reason = release(row);
            } catch (ApiException ex) {
                reason = ex.error().code();
            } catch (DataAccessException ex) {
                reason = "DATABASE_UNAVAILABLE";
            }
            if (reason == null) {
                verified++;
            } else {
                pending.add(new Pending(row.customerId(), row.requestId(), row.reservationId(),
                        new Slot(row.date(), row.startTime(), row.endTime()), reason));
            }
        }
        if (!pending.isEmpty() || created.isEmpty()) {
            var status = pending.isEmpty() ? CleanupStatus.NOT_NEEDED : CleanupStatus.REVIEW_REQUIRED;
            return new Cleanup(status, verified, "NOT_CHECKED", pending);
        }
        // 所有已知预约都已回查为取消，再核对原选座区间。若座位被别人订走，绝不尝试取消其他订单。
        String seatCheck;
        try {
            var free = rooms.available(project, version, candidate.date(), candidate.startTime(), candidate.endTime());
            seatCheck = free.availableSeatIds().contains(seat) ? "AVAILABLE" : "NOT_AVAILABLE";
        } catch (ApiException ex) {
            seatCheck = ex.error().code();
        } catch (DataAccessException ex) {
            seatCheck = "DATABASE_UNAVAILABLE";
        }
        var status = "AVAILABLE".equals(seatCheck) ? CleanupStatus.VERIFIED : CleanupStatus.REVIEW_REQUIRED;
        return new Cleanup(status, verified, seatCheck, pending);
    }

    private String release(Reservation original) {
        var current = query(original);
        var expected = cancelled(original);
        if (expected.equals(current)) {
            return null;
        }
        if (!original.equals(current)) {
            return "RESERVATION_CHANGED";
        }
        if (cancelAttempted.contains(original)) {
            return "CANCELLATION_UNCONFIRMED";
        }
        // 再次核对全部字段后才取消。已经尝试过取消的订单只读回查，不自动重发写入。
        if (!expected.equals(cancel(original)) || !expected.equals(query(original))) {
            return "CANCELLATION_UNCONFIRMED";
        }
        return null;
    }
}
