package com.devarena.incident;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

import com.devarena.integration.model.StudyRoom;
import com.devarena.integration.model.StudyRoom.Reservation;
import com.devarena.integration.service.NotificationSimulator;
import com.devarena.integration.service.NotificationSimulator.Delivery;

/** 各时间点以本轮通知会话开启为零点。只保存模拟送达证据，不保存临时标识或通知原文。 */
public record NotificationEvidence(int delayMs, Long receivedNanos, Long confirmedNanos, Long checkedNanos,
                                   Long deliveredNanos, Long actualDelayMs, String receiptId, String reservationId,
                                   Reservation reservationDuringDelay) {

    static NotificationEvidence capture(int delayMs, Long received, Long confirmed, Long checked,
                                        Reservation observed, Delivery delivery) {
        if (delivery == null) {
            return new NotificationEvidence(delayMs, received, confirmed, checked, null, null, null, null, null);
        }
        long end = delivery.deliveredNanos();
        long actual = TimeUnit.NANOSECONDS.toMillis(end - delivery.receivedNanos());
        return new NotificationEvidence(delayMs, delivery.receivedNanos(), confirmed, checked, end, actual,
                delivery.receipt().receiptId(), delivery.receipt().reservationId(),
                checked != null && checked < end ? observed : null);
    }

    boolean triggered() {
        return actualDelayMs != null && actualDelayMs >= delayMs;
    }

    boolean matches(IncidentReport report) {
        if (report.plannedAttempts() != 1 || delayMs < NotificationSimulator.MIN_DELAY_MS
                || delayMs > NotificationSimulator.MAX_DELAY_MS || report.triggered() != triggered()
                || !valid(receivedNanos, report) || !valid(confirmedNanos, report)
                || !valid(checkedNanos, report) || !valid(deliveredNanos, report)) {
            return false;
        }
        var attempt = report.attempts().isEmpty() ? null : report.attempts().getFirst();
        if (attempt != null && attempt.participant() != null) {
            return false;
        }
        boolean created = attempt != null && Integer.valueOf(201).equals(attempt.httpStatus());
        if (created != (confirmedNanos != null) || (created && attempt.reservation() == null)
                || (receivedNanos != null && attempt == null)) {
            return false;
        }
        if (checkedNanos != null && (receivedNanos == null || confirmedNanos == null
                || checkedNanos < receivedNanos || checkedNanos < confirmedNanos)) {
            return false;
        }
        if (deliveredNanos == null) {
            return report.status() == IncidentReport.Status.BLOCKED && receiptId == null
                    && actualDelayMs == null && reservationId == null && reservationDuringDelay == null;
        }
        if (receivedNanos == null || deliveredNanos < receivedNanos || !StudyRoom.validId(receiptId)
                || !StudyRoom.validId(reservationId) || actualDelayMs == null
                || actualDelayMs != TimeUnit.NANOSECONDS.toMillis(deliveredNanos - receivedNanos)
                || (reservationDuringDelay != null) != (checkedNanos != null && checkedNanos < deliveredNanos)) {
            return false;
        }
        if (report.status() != IncidentReport.Status.PASSED) {
            return true;
        }
        return "NOTIFICATION_DELAY_VERIFIED".equals(report.code()) && reservationDuringDelay != null
                && reservationId.equals(reservationDuringDelay.reservationId())
                && Objects.equals(reservationDuringDelay, report.queriedReservation());
    }

    private static boolean valid(Long nanos, IncidentReport report) {
        return nanos == null || nanos >= 0 && TimeUnit.NANOSECONDS.toMillis(nanos) <= report.durationMs();
    }
}
