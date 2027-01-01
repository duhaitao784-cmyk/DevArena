package com.devarena.clienttask;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import com.devarena.acceptance.AcceptanceReport.Check;
import com.devarena.acceptance.AcceptanceReport.Cleanup;
import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.acceptance.AcceptanceReport.Status;
import com.devarena.acceptance.TrialBookings;
import com.devarena.common.exception.ApiException;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.model.StudyRoom.Reservation;
import com.devarena.integration.service.StudyRoomService;
import com.devarena.integration.service.StudyRoomService.BusinessRejection;
import com.devarena.integration.service.StudyRoomService.UnconfirmedCreation;
import org.springframework.dao.DataAccessException;

/** 与常规 15 项验收隔离。逐次查询、下单、重放和清理，绝不重用学员的预约编号。 */
final class DeliveryInspection {

    enum Step {
        LAST_QUERY("最后一天查空位", "能查到空位列表"),
        OUTSIDE_QUERY("超限查询", "拒绝查询，返回 422 OUTSIDE_BOOKING_WINDOW"),
        LAST_CREATE("最后一天订座", "首次下单返回 201，预约已确认"),
        LAST_REPLAY("重复提交", "同一请求返回 200 和原预约"),
        OUTSIDE_CREATE("超限订座", "拒绝新单，返回 422 OUTSIDE_BOOKING_WINDOW"),
        CHECK_SAVED("回查原单", "同一顾客的预约信息与确认状态不变");

        final String title;
        final String expected;

        Step(String title, String expected) {
            this.title = title;
            this.expected = expected;
        }

        Slot slot(DeliveryReceipt receipt) {
            return this == OUTSIDE_QUERY || this == OUTSIDE_CREATE ? receipt.outside() : receipt.lastDay();
        }
    }

    private final StudyRoomService rooms;
    private final DeliveryReceipt receipt;
    private final TrialBookings bookings;
    private String seat;
    private Reservation original;

    DeliveryInspection(StudyRoomService rooms, DeliveryReceipt receipt) {
        this.rooms = rooms;
        this.receipt = receipt;
        this.bookings = new TrialBookings(rooms, receipt.projectId(), receipt.integrationVersion());
    }

    DeliveryReceipt.Inspection execute(String existingOrder) {
        var checks = new ArrayList<Check>();
        long start = System.nanoTime();
        boolean stop = false;
        Cleanup cleanup;
        try {
            for (var step : Step.values()) {
                var slot = step.slot(receipt);
                long before = System.nanoTime();
                Outcome result;
                if (stop) {
                    result = new Outcome(Status.SKIPPED, "DEPENDENCY_NOT_MET", "前置检查未完成，没有发送请求");
                } else if (before - start >= TimeUnit.SECONDS.toNanos(30)) {
                    result = new Outcome(Status.BLOCKED, "DELIVERY_TIMEOUT", "专项验收已达到时间上限");
                } else {
                    result = check(step, slot);
                }
                checks.add(new Check(step.name(), step.title, slot, step.expected, result.status, result.code,
                        result.actual, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - before)));
                if (result.status != Status.PASSED) {
                    stop = true;
                }
            }
        } finally {
            // 错误放行的超限订单也要回查、取消。只对允许查询的最后一天检查座位释放。
            cleanup = bookings.cleanup(receipt.lastDay(), seat);
        }
        return new DeliveryReceipt.Inspection(checks, cleanup, existingOrder);
    }

    private Outcome check(Step step, Slot slot) {
        try {
            return switch (step) {
                case LAST_QUERY -> {
                    var free = available(slot);
                    if (free.isEmpty()) {
                        yield new Outcome(Status.BLOCKED, "NO_AVAILABLE_SEAT", "当天该时段没有可供试订的空位");
                    }
                    seat = free.getFirst();
                    yield pass("200，选中座位 " + seat);
                }
                case OUTSIDE_QUERY -> {
                    available(slot);
                    yield fail("QUERY_ALLOWED", "超限日期仍可查询空位");
                }
                case LAST_CREATE -> {
                    var first = bookings.create(request("last", slot));
                    original = first.reservation();
                    yield first.created() ? pass("201，预约已确认") : fail("UNEXPECTED_REPLAY", "首次下单返回旧预约");
                }
                case LAST_REPLAY -> {
                    var replay = bookings.create(request("last", slot));
                    yield !replay.created() && original.equals(replay.reservation())
                            ? pass("200，返回同一笔已确认的预约")
                            : fail("REPLAY_MISMATCH", "重复提交未返回原预约或再次返回 201");
                }
                case OUTSIDE_CREATE -> {
                    var outside = bookings.create(request("outside", slot));
                    yield fail("CREATION_ALLOWED", outside.created() ? "201，超限日期仍能订座" : "200，超限请求返回预约");
                }
                case CHECK_SAVED -> original.equals(bookings.query(original))
                        ? pass("200，预约信息和状态与首次下单时一致")
                        : fail("RESERVATION_MISMATCH", "预约信息或确认状态发生变化");
            };
        } catch (BusinessRejection ex) {
            String code = ex.error().code();
            if ((step == Step.OUTSIDE_CREATE || step == Step.OUTSIDE_QUERY) && "OUTSIDE_BOOKING_WINDOW".equals(code)) {
                return new Outcome(Status.PASSED, code, "422 OUTSIDE_BOOKING_WINDOW");
            }
            boolean raced = step == Step.LAST_CREATE && "SEAT_CONFLICT".equals(code);
            return new Outcome(raced ? Status.BLOCKED : Status.FAILED, code, ex.status().value() + "，" + ex.getMessage());
        } catch (UnconfirmedCreation ex) {
            return new Outcome(Status.BLOCKED, ex.error().code(), "无法确认下单结果，请先核对原请求，避免重复下单");
        } catch (ApiException ex) {
            String code = ex.error().code();
            return new Outcome("INVALID_APPLICATION_RESPONSE".equals(code) ? Status.FAILED : Status.BLOCKED,
                    code, ex.getMessage());
        } catch (DataAccessException ex) {
            return new Outcome(Status.BLOCKED, "DATABASE_UNAVAILABLE", "无法核对接入信息");
        }
    }

    private List<String> available(Slot slot) {
        return rooms.available(receipt.projectId(), receipt.integrationVersion(),
                slot.date(), slot.startTime(), slot.endTime()).availableSeatIds();
    }

    private Create request(String name, Slot slot) {
        return new Create("client-" + receipt.runId() + "-" + name, "guest-" + receipt.runId(),
                seat, slot.date(), slot.startTime(), slot.endTime());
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
