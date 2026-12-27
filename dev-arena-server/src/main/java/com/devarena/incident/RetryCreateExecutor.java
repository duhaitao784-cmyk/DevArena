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
import com.devarena.incident.IncidentCatalog.Action;
import com.devarena.incident.IncidentReport.Attempt;
import com.devarena.incident.IncidentReport.Status;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.model.StudyRoom.Reservation;
import com.devarena.integration.service.StudyRoomService;
import com.devarena.integration.service.StudyRoomService.BusinessRejection;
import com.devarena.integration.service.StudyRoomService.Creation;
import com.devarena.integration.service.StudyRoomService.UnconfirmedCreation;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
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

    private record Outcome(Status status, String code, String message) {
    }

    /** 只有本轮状态可变。学员应用只能通过已有的项目绑定和受校验的业务接口访问。 */
    private static final class Run {

        private final Context context;
        private final StudyRoomService rooms;
        private final TrialBookings bookings;
        private final String runId = UUID.randomUUID().toString();
        private final String customerId = "guest-" + runId;
        private final String requestId = "drill-" + runId;
        private final List<Attempt> attempts = new ArrayList<>();
        private final long start = System.nanoTime();
        private String seat;
        private Reservation queried;
        private Boolean occupied;

        Run(Context context, StudyRoomService rooms) {
            this.context = context;
            this.rooms = rooms;
            bookings = new TrialBookings(rooms, context.projectId(), context.baseline().integrationVersion());
        }

        IncidentReport execute() {
            var startedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            var incident = context.incident();
            int planned = incident.plan().attempts();
            Outcome outcome;
            Cleanup cleanup;
            try {
                outcome = submitAndVerify(planned);
            } catch (BusinessRejection ex) {
                // 首次下单失败（例如座位刚被抢走）时，重复提交条件尚未成立。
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
                outcome = new Outcome(Status.BLOCKED, "CLEANUP_REQUIRED", "重试回执一致，但预约清理或座位恢复仍需复核");
            }
            return new IncidentReport(runId, context.projectId(), incident.id(), incident.brief().title(),
                    context.catalogRevision(), context.baseline(), startedAt, elapsed(start), outcome.status(),
                    outcome.code(), outcome.message(), triggered(), context.slot(), seat, customerId, requestId,
                    planned, attempts, queried, occupied, cleanup);
        }

        private Outcome submitAndVerify(int planned) {
            var slot = context.slot();
            var available = availableSeats();
            if (available.isEmpty()) {
                return new Outcome(Status.BLOCKED, "NO_AVAILABLE_SEAT", "演练时段没有可用座位，未提交预约");
            }
            seat = available.getFirst();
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
            checkTime();
            queried = bookings.query(first.reservation());
            if (!first.reservation().equals(queried)) {
                return new Outcome(Status.FAILED, "RESERVATION_MISMATCH", "回查的预约与提交回执不一致");
            }
            occupied = !availableSeats().contains(seat);
            if (!occupied) {
                return new Outcome(Status.FAILED, "SEAT_STILL_AVAILABLE", "已确认的预约未占用原时段的座位");
            }
            return new Outcome(Status.PASSED, "RETRY_VERIFIED", "首次创建与全部重试指向同一笔已确认预约，座位占用符合预期");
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

        private boolean triggered() {
            return attempts.size() >= 2 && attempts.get(1).httpStatus() != null;
        }

        private List<String> availableSeats() {
            checkTime();
            var slot = context.slot();
            return rooms.available(context.projectId(), context.baseline().integrationVersion(),
                    slot.date(), slot.startTime(), slot.endTime()).availableSeatIds();
        }

        private void checkTime() {
            if (System.nanoTime() - start >= TimeUnit.SECONDS.toNanos(30)) {
                throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "INCIDENT_TIMEOUT", "演练达到时间上限，停止新请求并清理");
            }
        }

        private static long elapsed(long since) {
            return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - since);
        }
    }
}
