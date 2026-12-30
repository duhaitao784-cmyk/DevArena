package com.devarena.studyroom;

import com.devarena.studyroom.ReservationService.Reservation;

/** 普通回执和通知使用相同的九个字段，时间精确到分钟。 */
record ReservationReceipt(long projectId, String reservationId, String requestId, String customerId,
                          String seatId, String date, String startTime, String endTime, String status) {

    static ReservationReceipt from(long projectId, Reservation reservation) {
        var booking = reservation.booking();
        var slot = booking.slot();
        return new ReservationReceipt(projectId, reservation.id(), booking.requestId(), booking.customerId(),
                booking.seatId(), slot.date().toString(), slot.start().toString(), slot.end().toString(),
                reservation.cancelled() ? "CANCELLED" : "CONFIRMED");
    }
}
