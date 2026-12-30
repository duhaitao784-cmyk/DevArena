package com.devarena.acceptance;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import com.devarena.acceptance.AcceptanceReport.Check;
import com.devarena.acceptance.AcceptanceReport.Cleanup;
import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.acceptance.AcceptanceReport.Status;
import com.devarena.acceptance.StudyRoomSuite.Step;
import com.devarena.common.exception.ApiException;
import com.devarena.integration.model.ApplicationManifest;
import com.devarena.integration.model.StudyRoom.Availability;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.model.StudyRoom.Reservation;
import com.devarena.integration.service.StudyRoomService;
import com.devarena.integration.service.StudyRoomService.BusinessRejection;
import org.springframework.dao.DataAccessException;

/** 以两个模拟顾客执行固定的黑盒验收。每次实例只服务于一次同步调用。 */
final class StudyRoomRun {

    private static final long RUN_BUDGET_NANOS = TimeUnit.SECONDS.toNanos(30);

    private final String id = UUID.randomUUID().toString();
    private final StudyRoomService rooms;
    private final long project;
    private final int version;
    private final ApplicationManifest manifest;
    private final StudyRoomPlan plan;
    private final TrialBookings bookings;

    private String seat;
    private Reservation original;

    StudyRoomRun(StudyRoomService rooms, long project, int version, ApplicationManifest manifest, StudyRoomPlan plan) {
        this.rooms = rooms;
        this.project = project;
        this.version = version;
        this.manifest = manifest;
        this.plan = plan;
        this.bookings = new TrialBookings(rooms, project, version);
    }

    AcceptanceReport execute() {
        var startedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        long start = System.nanoTime();
        var checks = new ArrayList<Check>();
        Cleanup cleanup;
        boolean stopped = false;
        try {
            for (var step : Step.values()) {
                var definition = step.forWindow(plan.rule().maxDaysAhead());
                long before = System.nanoTime();
                Slot slot = slot(step);
                Outcome result;
                if (stopped) {
                    result = new Outcome(Status.SKIPPED, "DEPENDENCY_NOT_MET", "前置步骤未完成，未发送请求");
                } else if (before - start >= RUN_BUDGET_NANOS) {
                    result = new Outcome(Status.BLOCKED, "ACCEPTANCE_TIMEOUT", "已达到验收时间上限，停止发起新用例");
                } else {
                    result = evaluate(step, slot);
                }
                checks.add(new Check(definition.id(), definition.title(), slot, definition.expected(), result.status(),
                        result.code(), result.actual(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - before)));
                if (result.status() == Status.BLOCKED || "INVALID_APPLICATION_RESPONSE".equals(result.code())
                        || result.status() == Status.FAILED && !independent(step)) {
                    stopped = true;
                }
            }
        } finally {
            // 验收中止也要清理，清理仍受每次请求的超时限制和原接入版本约束。
            cleanup = bookings.cleanup(plan.candidate(), seat);
        }
        return AcceptanceReport.summarize(id, project, version, manifest, startedAt, start, seat, plan.original(),
                checks, cleanup, plan.rule());
    }

    private boolean independent(Step step) {
        return step == Step.LAST_BOOKABLE_DAY || step == Step.OUTSIDE_WINDOW || step == Step.OUTSIDE_HOURS;
    }

    private Slot slot(Step step) {
        return switch (step) {
            case LAST_BOOKABLE_DAY -> plan.lastDay();
            case OUTSIDE_WINDOW -> plan.beyondWindow();
            case OUTSIDE_HOURS -> plan.closed();
            case SELECT_SEAT -> plan.candidate();
            case HIDE_OCCUPIED, REJECT_OVERLAP -> plan.overlap();
            case ADJACENT -> plan.adjacent();
            default -> plan.original();
        };
    }

    private Outcome evaluate(Step step, Slot slot) {
        try {
            return switch (step) {
                case LAST_BOOKABLE_DAY -> {
                    available(slot);
                    yield pass("200，允许查询预约窗口的最后一天");
                }
                case OUTSIDE_WINDOW -> expectRejection("OUTSIDE_BOOKING_WINDOW", () -> available(slot));
                case OUTSIDE_HOURS -> expectRejection("OUTSIDE_BUSINESS_HOURS", () -> available(slot));
                case SELECT_SEAT -> select(slot);
                case CREATE -> create(slot);
                case REPLAY_CREATE -> replay(slot);
                case QUERY_CONFIRMED -> verify(original, bookings.query(original));
                case HIDE_OCCUPIED -> checkSeat(slot, false);
                case REJECT_OVERLAP -> expectRejection("SEAT_CONFLICT",
                        () -> bookings.create(request("b", "overlap", slot)));
                case ADJACENT, RELEASE -> checkSeat(slot, true);
                case CANCEL, REPLAY_CANCEL -> verify(TrialBookings.cancelled(original), bookings.cancel(original));
                case QUERY_CANCELLED -> verify(TrialBookings.cancelled(original), bookings.query(original));
                case REBOOK -> rebook(slot);
            };
        } catch (BusinessRejection ex) {
            // 首次下单被其他顾客抢先，或门店采用了更长的取消提前量时，本轮不具备验收条件。
            boolean blocked = step == Step.CREATE && "SEAT_CONFLICT".equals(ex.error().code())
                    || step == Step.CANCEL && "CANCELLATION_TOO_LATE".equals(ex.error().code());
            Status status = blocked ? Status.BLOCKED : Status.FAILED;
            return new Outcome(status, ex.error().code(), ex.status().value() + "，" + ex.getMessage());
        } catch (ApiException ex) {
            Status status = "INVALID_APPLICATION_RESPONSE".equals(ex.error().code()) ? Status.FAILED : Status.BLOCKED;
            return new Outcome(status, ex.error().code(), ex.getMessage());
        } catch (DataAccessException ex) {
            return new Outcome(Status.BLOCKED, "DATABASE_UNAVAILABLE", "无法复核项目或接入信息");
        }
    }

    private Availability available(Slot slot) {
        return rooms.available(project, version, slot.date(), slot.startTime(), slot.endTime());
    }

    private Outcome select(Slot slot) {
        var free = available(slot).availableSeatIds();
        if (free.isEmpty()) {
            return new Outcome(Status.BLOCKED, "NO_AVAILABLE_SEAT", "该时段没有可用于验收的空位，未创建预约");
        }
        seat = free.getFirst();
        return pass("选中座位 " + seat);
    }

    private Outcome checkSeat(Slot slot, boolean expected) {
        boolean present = available(slot).availableSeatIds().contains(seat);
        String actual = "座位 " + seat + (present ? " 在空位列表中" : " 不在空位列表中");
        return present == expected ? pass(actual) : fail("SEAT_AVAILABILITY_MISMATCH", actual);
    }

    private Create request(String customer, String suffix, Slot slot) {
        return new Create("test-" + id + "-" + suffix, "guest-" + id + "-" + customer,
                seat, slot.date(), slot.startTime(), slot.endTime());
    }

    private Outcome create(Slot slot) {
        var result = bookings.create(request("a", "first", slot));
        original = result.reservation();
        return result.created() ? pass("201，已确认预约 " + original.reservationId())
                : fail("UNEXPECTED_REPLAY", "首次请求返回 200，无法确认是新预约");
    }

    private Outcome replay(Slot slot) {
        var result = bookings.create(request("a", "first", slot));
        if (result.created()) {
            return fail("DUPLICATE_CREATION", "相同参数重试再次返回 201");
        }
        return verify(original, result.reservation());
    }

    private Outcome rebook(Slot slot) {
        var result = bookings.create(request("b", "next", slot));
        if (!result.created() || original.reservationId().equals(result.reservation().reservationId())) {
            return fail("REBOOKING_MISMATCH", "重新预订未生成新的预约编号");
        }
        return pass("201，已确认新预约 " + result.reservation().reservationId());
    }

    private Outcome verify(Reservation expected, Reservation actual) {
        if (!expected.equals(actual)) {
            return fail("RESERVATION_MISMATCH", "预约编号、请求编号、座位、时段或状态与原预约不一致");
        }
        return pass("200，预约 " + actual.reservationId() + " 的状态为 " + actual.status());
    }

    private Outcome expectRejection(String expected, Runnable operation) {
        try {
            operation.run();
            return fail("EXPECTED_REJECTION", "应用接受了应被拒绝的请求");
        } catch (BusinessRejection ex) {
            if (!expected.equals(ex.error().code())) {
                throw ex;
            }
            return new Outcome(Status.PASSED, expected, ex.status().value() + " " + expected);
        }
    }

    private record Outcome(Status status, String code, String actual) {
    }

    private static Outcome pass(String actual) {
        return new Outcome(Status.PASSED, "OK", actual);
    }

    private static Outcome fail(String code, String actual) {
        return new Outcome(Status.FAILED, code, actual);
    }
}
