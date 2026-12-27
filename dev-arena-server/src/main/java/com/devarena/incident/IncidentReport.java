package com.devarena.incident;

import java.time.Instant;
import java.util.List;

import com.devarena.acceptance.AcceptanceReport.Cleanup;
import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.integration.model.StudyRoom;
import com.devarena.integration.model.StudyRoom.Reservation;
import com.fasterxml.jackson.annotation.JsonInclude;

/** 只保留本轮的标识、经过协议校验的回执和回查结果。不保存原始响应或导演计划。 */
public record IncidentReport(String runId, long projectId, String incidentId, String title, int catalogRevision,
                             Baseline baseline, Instant startedAt, long durationMs, Status status,
                             String code, String message, boolean triggered, Slot slot, String seatId,
                             String customerId, String requestId, int plannedAttempts, List<Attempt> attempts,
                             Reservation queriedReservation, Boolean seatOccupied, Cleanup cleanup,
                             @JsonInclude(JsonInclude.Include.NON_NULL) SeatRaceEvidence race,
                             @JsonInclude(JsonInclude.Include.NON_NULL) NotificationEvidence notification) {

    public IncidentReport {
        attempts = List.copyOf(attempts);
    }

    public enum Status { PASSED, FAILED, BLOCKED }

    /** 历史只按报告自身的证据核对，不能用当前目录或应用状态补齐缺失的回执。 */
    boolean hasCompleteEvidence() {
        if (baseline == null || startedAt == null || slot == null || cleanup == null || status == null
                || plannedAttempts < (notification == null ? 2 : 1) || attempts.size() > plannedAttempts) {
            return false;
        }
        for (int i = 0; i < attempts.size(); i++) {
            var attempt = attempts.get(i);
            if (attempt.number() != i + 1 || attempt.durationMs() < 0 || attempt.code() == null) {
                return false;
            }
        }
        if (notification != null) {
            if (race != null || !notification.matches(this)) {
                return false;
            }
        } else if (race != null) {
            if (!race.matches(this)) {
                return false;
            }
        } else if (plannedAttempts > 3 || attempts.stream().anyMatch(a -> a.participant() != null)
                || triggered != (attempts.size() >= 2 && attempts.get(1).httpStatus() != null)) {
            return false;
        }
        if (status != Status.PASSED) {
            return status == Status.BLOCKED || triggered;
        }
        if (!triggered || attempts.size() != plannedAttempts || queriedReservation == null
                || !Boolean.TRUE.equals(seatOccupied) || cleanup.status() != CleanupStatus.VERIFIED
                || cleanup.verifiedCancelled() != 1 || !cleanup.pending().isEmpty()
                || !"AVAILABLE".equals(cleanup.seatCheck()) || !StudyRoom.validId(queriedReservation.reservationId())) {
            return false;
        }
        var expected = new Reservation(projectId, queriedReservation.reservationId(), requestId, customerId, seatId,
                slot.date(), slot.startTime(), slot.endTime(), StudyRoom.Status.CONFIRMED);
        return expected.equals(queriedReservation) && (race != null || attempts.stream().allMatch(attempt ->
                Integer.valueOf(attempt.number() == 1 ? 201 : 200).equals(attempt.httpStatus())
                        && expected.equals(attempt.reservation())));
    }

    public record Baseline(String acceptanceRunId, int integrationVersion, String applicationVersion,
                           String scenarioId, int scenarioRevision, String suiteVersion) {
    }

    /** 只有确认收到有效的业务回执时才填写 httpStatus。连接故障不能冒充学员应用的业务响应。 */
    public record Attempt(int number, Integer httpStatus, String code, Reservation reservation, long durationMs,
                          @JsonInclude(JsonInclude.Include.NON_NULL) SeatRaceEvidence.Participant participant) {
        Attempt(int number, Integer httpStatus, String code, Reservation reservation, long durationMs) {
            this(number, httpStatus, code, reservation, durationMs, null);
        }
    }
}
