package com.devarena.incident;

import com.devarena.incident.IncidentCatalog.Action;
import com.devarena.incident.IncidentReport.Status;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.model.StudyRoom.Reservation;
import com.devarena.integration.service.NotificationSimulator;
import com.devarena.integration.service.StudyRoomService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("mysql")
final class DelayNotificationExecutor implements IncidentExecutor {

    private final StudyRoomService rooms;
    private final NotificationSimulator simulator;

    DelayNotificationExecutor(StudyRoomService rooms, NotificationSimulator simulator) {
        this.rooms = rooms;
        this.simulator = simulator;
    }

    @Override
    public Action action() {
        return Action.DELAY_NOTIFICATION;
    }

    @Override
    public IncidentReport execute(Context context) {
        return new Run(context, rooms, simulator).execute();
    }

    private static final class Run extends StudyRoomIncidentRun {

        private final NotificationSimulator simulator;
        private final int delayMs;

        Run(Context context, StudyRoomService rooms, NotificationSimulator simulator) {
            super(context, rooms, 1);
            this.simulator = simulator;
            delayMs = context.incident().plan().delayMs();
            customerId = "guest-" + runId;
            requestId = "notice-" + runId;
            notification = NotificationEvidence.capture(delayMs, null, null, null, null, null);
        }

        @Override
        boolean triggered() {
            return notification.triggered();
        }

        @Override
        Outcome submitAndVerify() {
            var slot = context.slot();
            var request = new Create(requestId, customerId, seat, slot.date(), slot.startTime(), slot.endTime());
            Reservation original;
            try (var session = simulator.open(context.projectId(), request, delayMs)) {
                Long confirmed = null;
                Long checked = null;
                Reservation observed = null;
                try {
                    var first = submit(request, session);
                    if (!first.created()) {
                        return new Outcome(Status.BLOCKED, "UNEXPECTED_REPLAY", "新请求返回重放回执，无法确认预约归属");
                    }
                    original = first.reservation();
                    confirmed = session.elapsedNanos();
                    if (session.awaitArrival() == null) {
                        return new Outcome(Status.BLOCKED, "NOTIFICATION_NOT_OBSERVED", "未收到本轮有效通知，请核对应用的通知调用和本机端口");
                    }
                    if (!session.isDelivered()) {
                        checkTime();
                        observed = bookings.query(original);
                        checked = session.elapsedNanos();
                    }
                } finally {
                    // 即使预约响应超时或中途回查失败，也保留已经观测到的通知证据。
                    var received = session.finishReceiving();
                    var delivery = received == null ? null : session.awaitDelivery();
                    notification = NotificationEvidence.capture(delayMs, received, confirmed, checked, observed, delivery);
                }
            }
            if (!triggered()) {
                return new Outcome(Status.BLOCKED, "NOTIFICATION_DELAY_UNVERIFIED", "缺少可核实的延迟送达回执");
            }
            if (!original.reservationId().equals(notification.reservationId())) {
                return new Outcome(Status.FAILED, "NOTIFICATION_MISMATCH", "通知中的预约编号与创建回执不一致");
            }
            if (notification.confirmedNanos() >= notification.deliveredNanos()) {
                return new Outcome(Status.FAILED, "CONFIRMATION_AFTER_NOTIFICATION", "平台在通知送达后才确认预约创建成功");
            }
            if (notification.reservationDuringDelay() == null) {
                return new Outcome(Status.BLOCKED, "NOTIFICATION_WINDOW_MISSED", "预约回查完成时通知已送达，无法验证等待期间的状态");
            }
            if (!original.equals(notification.reservationDuringDelay())) {
                return new Outcome(Status.FAILED, "PENDING_RESERVATION_MISMATCH", "通知等待期间的预约与创建回执不一致");
            }
            return verifyReservation(original, "NOTIFICATION_DELAY_VERIFIED",
                    "通知送达前已查到有效预约，通知与送达后的预约一致，座位占用已核实");
        }
    }
}
