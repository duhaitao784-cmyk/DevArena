package com.devarena.incident;

import com.devarena.incident.IncidentCatalog.Action;
import com.devarena.incident.IncidentReport.Attempt;
import com.devarena.incident.IncidentReport.Status;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.service.StudyRoomService;
import com.devarena.integration.service.StudyRoomService.BusinessRejection;
import com.devarena.integration.service.StudyRoomService.Creation;
import com.devarena.integration.service.StudyRoomService.UnconfirmedCreation;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("mysql")
final class RetryCreateExecutor implements IncidentExecutor {

    private final StudyRoomService rooms;

    RetryCreateExecutor(StudyRoomService rooms) {
        this.rooms = rooms;
    }

    @Override
    public Action action() {
        return Action.RETRY_CREATE;
    }

    @Override
    public IncidentReport execute(Context context) {
        return new Run(context, rooms).execute();
    }

    private static final class Run extends StudyRoomIncidentRun {

        Run(Context context, StudyRoomService rooms) {
            super(context, rooms, context.incident().plan().attempts());
            customerId = "guest-" + runId;
            requestId = "drill-" + runId;
        }

        @Override
        Outcome submitAndVerify() {
            var slot = context.slot();
            var request = new Create(requestId, customerId, seat, slot.date(), slot.startTime(), slot.endTime());
            var first = submit(request);
            if (!first.created()) {
                return new Outcome(Status.BLOCKED, "UNEXPECTED_REPLAY", "首次请求返回了重放回执，无法确认预约归属");
            }
            // 平台保留首次回执供核验和清理，模拟顾客未看到该回执。重试前不查询、不换号。
            for (int i = 1; i < planned; i++) {
                var retry = submit(request);
                if (retry.created()) {
                    return new Outcome(Status.FAILED, "DUPLICATE_CREATION", "相同请求再次返回了 201");
                }
                if (!first.reservation().equals(retry.reservation())) {
                    return new Outcome(Status.FAILED, "REPLAY_MISMATCH", "重试回执与第一次确认的预约不一致");
                }
            }
            return verifyReservation(first.reservation(), "RETRY_VERIFIED",
                    "首次创建与全部重试指向同一笔已确认预约，座位占用符合预期");
        }

        private Creation submit(Create request) {
            checkTime();
            int number = attempts.size() + 1;
            long before = System.nanoTime();
            try {
                var result = bookings.create(request);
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

        @Override
        boolean triggered() {
            return attempts.size() >= 2 && attempts.get(1).httpStatus() != null;
        }
    }
}
