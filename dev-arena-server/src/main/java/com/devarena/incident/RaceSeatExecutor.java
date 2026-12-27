package com.devarena.incident;

import java.util.stream.IntStream;

import com.devarena.incident.IncidentCatalog.Action;
import com.devarena.incident.IncidentReport.Attempt;
import com.devarena.incident.IncidentReport.Status;
import com.devarena.incident.SeatRaceEvidence.Participant;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.service.StudyRoomService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("mysql")
final class RaceSeatExecutor implements IncidentExecutor {

    private final StudyRoomService rooms;

    RaceSeatExecutor(StudyRoomService rooms) {
        this.rooms = rooms;
    }

    @Override
    public Action action() {
        return Action.RACE_SEAT;
    }

    @Override
    public IncidentReport execute(Context context) {
        return new Run(context, rooms).execute();
    }

    private static final class Run extends StudyRoomIncidentRun {

        Run(Context context, StudyRoomService rooms) {
            super(context, rooms, context.incident().plan().participants());
            race = SeatRaceEvidence.measure(planned, attempts);
        }

        @Override
        boolean triggered() {
            return race.triggered(attempts);
        }

        @Override
        Outcome submitAndVerify() {
            var slot = context.slot();
            var requests = IntStream.rangeClosed(1, planned)
                    .mapToObj(i -> new Create("race-" + runId + "-" + i, "guest-" + runId + "-" + i,
                            seat, slot.date(), slot.startTime(), slot.endTime())).toList();
            for (var result : bookings.createTogether(requests)) {
                var request = result.request();
                var participant = new Participant(request.customerId(), request.requestId(),
                        result.startedNanos(), result.responseNanos());
                attempts.add(new Attempt(attempts.size() + 1, result.httpStatus(), result.code(),
                        result.reservation(), result.durationMs(), participant));
            }

            race = SeatRaceEvidence.measure(planned, attempts);
            if (race.winnerNumber() != null) {
                var winner = attempts.get(race.winnerNumber() - 1).participant();
                customerId = winner.customerId();
                requestId = winner.requestId();
            }
            for (var attempt : attempts) {
                if (attempt.httpStatus() == null) {
                    return new Outcome(Status.BLOCKED, attempt.code(),
                            "未能确认所有顾客的提交结果，已停止提交。请核对各请求编号和清理记录");
                }
            }
            if (!triggered()) {
                return new Outcome(Status.BLOCKED, "NO_CONCURRENT_WINDOW", "未观测到所有预约请求的共同在途时间，无法确认并发抢座");
            }
            if (attempts.stream().filter(SeatRaceEvidence::created).count() > 1) {
                return new Outcome(Status.FAILED, "MULTIPLE_CREATIONS", "同一座位和时段有多位顾客收到创建成功回执");
            }
            if (attempts.stream().anyMatch(a -> a.httpStatus() == 200)) {
                return new Outcome(Status.FAILED, "UNEXPECTED_REPLAY", "独立的新请求收到了重放回执，请核对预约归属");
            }
            if (attempts.stream().anyMatch(a -> !SeatRaceEvidence.created(a) && !SeatRaceEvidence.conflict(a))) {
                return new Outcome(Status.FAILED, "EXPECTED_SEAT_CONFLICT", "未成功的顾客应收到 409 和 SEAT_CONFLICT");
            }
            if (race.winnerNumber() == null) {
                // 全员冲突时可能有演练外的顾客抢先订走，只查询空位，绝不尝试取消别人的预约。
                occupied = !availableSeats().contains(seat);
                return occupied
                        ? new Outcome(Status.BLOCKED, "SEAT_TAKEN", "所有请求都冲突，原座位已不可选，无法确认占用者")
                        : new Outcome(Status.FAILED, "NO_WINNER", "所有请求都返回座位冲突，但原座位仍可选");
            }
            var winner = attempts.get(race.winnerNumber() - 1).reservation();
            return verifyReservation(winner, "RACE_VERIFIED", "并发请求中仅一人预约成功，其余均收到座位冲突，预约和占座已核实");
        }
    }
}
