package com.devarena.incident;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import com.devarena.incident.IncidentReport.Attempt;
import com.devarena.incident.IncidentReport.Status;
import com.devarena.integration.model.StudyRoom;

/** 同一批次以同一单调时钟为起点。只反映平台 HTTP 调用的交集，不能推断对方事务如何调度。 */
public record SeatRaceEvidence(int participants, Long overlapNanos, Integer winnerNumber) {

    public record Participant(String customerId, String requestId, Long startedNanos, Long responseNanos) {
        boolean validWindow(Attempt attempt, long runDurationMs) {
            if (startedNanos == null) {
                return responseNanos == null && attempt.httpStatus() == null;
            }
            if (startedNanos < 0 || TimeUnit.NANOSECONDS.toMillis(startedNanos) > runDurationMs) {
                return false;
            }
            if (responseNanos == null) {
                return attempt.httpStatus() == null;
            }
            return responseNanos >= startedNanos && TimeUnit.NANOSECONDS.toMillis(responseNanos) <= runDurationMs
                    && TimeUnit.NANOSECONDS.toMillis(responseNanos - startedNanos) <= attempt.durationMs();
        }
    }

    static SeatRaceEvidence measure(int participants, List<Attempt> attempts) {
        var created = attempts.stream().filter(SeatRaceEvidence::created).toList();
        Integer winner = created.size() == 1 && attempts.size() == participants
                && attempts.stream().allMatch(a -> created(a) || conflict(a)) ? created.getFirst().number() : null;
        return new SeatRaceEvidence(participants, overlap(participants, attempts), winner);
    }

    /** null 表示时间证据不全，0 表示已经观测到各次调用，但没有共同的在途时间。 */
    private static Long overlap(int participants, List<Attempt> attempts) {
        if (attempts.size() != participants) {
            return null;
        }
        long lastStart = 0;
        long firstResponse = Long.MAX_VALUE;
        for (var attempt : attempts) {
            var row = attempt.participant();
            if (row == null || row.startedNanos() == null || row.responseNanos() == null) {
                return null;
            }
            lastStart = Math.max(lastStart, row.startedNanos());
            firstResponse = Math.min(firstResponse, row.responseNanos());
        }
        return Math.max(0, firstResponse - lastStart);
    }

    boolean triggered(List<Attempt> attempts) {
        return overlapNanos != null && overlapNanos > 0 && attempts.size() == participants
                && attempts.stream().allMatch(a -> a.httpStatus() != null);
    }

    static boolean created(Attempt attempt) {
        return Integer.valueOf(201).equals(attempt.httpStatus()) && "CREATED".equals(attempt.code());
    }

    static boolean conflict(Attempt attempt) {
        return Integer.valueOf(409).equals(attempt.httpStatus()) && "SEAT_CONFLICT".equals(attempt.code());
    }

    /** 回读时重新计算交集、获胜者和触发状态，避免仅凭摘要或单个 409 把串行请求记为并发通过。 */
    boolean matches(IncidentReport report) {
        var attempts = report.attempts();
        if (participants < 2 || participants > 4 || participants != report.plannedAttempts()
                || !attempts.isEmpty() && attempts.size() != participants
                || !equals(measure(participants, attempts)) || report.triggered() != triggered(attempts)) {
            return false;
        }
        var customers = new HashSet<String>();
        var requests = new HashSet<String>();
        for (var attempt : attempts) {
            var p = attempt.participant();
            if (p == null || !StudyRoom.validId(p.customerId()) || !StudyRoom.validId(p.requestId())
                    || !customers.add(p.customerId()) || !requests.add(p.requestId())
                    || !p.validWindow(attempt, report.durationMs())) {
                return false;
            }
            var row = attempt.reservation();
            if ((created(attempt) || Integer.valueOf(200).equals(attempt.httpStatus())) != (row != null)) {
                return false;
            }
            if (row != null && (row.projectId() != report.projectId() || !StudyRoom.validId(row.reservationId())
                    || !p.customerId().equals(row.customerId()) || !p.requestId().equals(row.requestId())
                    || !Objects.equals(report.seatId(), row.seatId()) || !Objects.equals(report.slot().date(), row.date())
                    || !Objects.equals(report.slot().startTime(), row.startTime())
                    || !Objects.equals(report.slot().endTime(), row.endTime()))) {
                return false;
            }
        }
        if (winnerNumber == null) {
            return report.status() != Status.PASSED && report.customerId() == null && report.requestId() == null;
        }
        var winner = attempts.get(winnerNumber - 1);
        return winner.participant().customerId().equals(report.customerId())
                && winner.participant().requestId().equals(report.requestId())
                && (report.status() != Status.PASSED || winner.reservation().equals(report.queriedReservation()));
    }
}
