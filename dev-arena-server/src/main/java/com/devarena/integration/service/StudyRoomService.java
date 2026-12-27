package com.devarena.integration.service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import com.devarena.common.exception.ApiException;
import com.devarena.integration.model.StudyRoom;
import com.devarena.integration.model.StudyRoom.Availability;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.model.StudyRoom.Reservation;
import com.devarena.integration.model.StudyRoom.Status;
import com.devarena.integration.model.StudyRoomAction;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;

import static com.devarena.integration.model.StudyRoomAction.CANCEL_RESERVATION;
import static com.devarena.integration.model.StudyRoomAction.CREATE_RESERVATION;
import static com.devarena.integration.model.StudyRoomAction.QUERY_AVAILABLE_SEATS;
import static com.devarena.integration.model.StudyRoomAction.QUERY_RESERVATION;

/** 学员应用持有预约和座位状态。平台负责校验请求、绑定、返回数据和业务错误的归属。 */
@Service
@Profile("mysql")
public class StudyRoomService {

    public record Creation(boolean created, Reservation reservation) {
    }

    /** 仅保留经过校验的回执。没有可靠业务响应时 httpStatus 为空，不能当作座位冲突。 */
    public record ConcurrentCreation(Create request, Integer httpStatus, String code, Reservation reservation,
                                     Long startedNanos, Long responseNanos, long durationMs) {
    }

    /** 已通过写入前的复核，但无法确认创建结果。调用者可以据此保留原请求号。 */
    public static final class UnconfirmedCreation extends ApiException {
        private UnconfirmedCreation(ApiException cause) {
            super(cause.status(), cause.error().code(), cause.getMessage(), cause);
        }
    }

    private final IntegrationService integrations;
    private final LearnerHttpClient client;

    public StudyRoomService(IntegrationService integrations, LearnerHttpClient client) {
        this.integrations = integrations;
        this.client = client;
    }

    public Availability available(long projectId, int version, String date, String startTime, String endTime) {
        StudyRoom.requireSlot(date, startTime, endTime);
        var reply = call(projectId, version, QUERY_AVAILABLE_SEATS, null,
                Map.of("date", date, "startTime", startTime, "endTime", endTime));
        var result = read(reply, Availability.class);
        var ids = result.availableSeatIds();
        if (result.projectId() != projectId || !date.equals(result.date())
                || !startTime.equals(result.startTime()) || !endTime.equals(result.endTime())
                || ids.size() > 200 || new HashSet<>(ids).size() != ids.size()
                || !ids.stream().allMatch(StudyRoom::validId)) {
            throw invalidResponse();
        }
        return result;
    }

    public Creation create(long projectId, int version, Create request) {
        return create(projectId, version, request, null);
    }

    public Creation create(long projectId, int version, Create request, NotificationSimulator.Session notification) {
        var fields = creationFields(request);
        String token = notification == null ? null : notification.tokenFor(projectId, request);
        int port = integrations.studyRoomPort(projectId, version, CREATE_RESERVATION);
        try {
            var reply = token == null ? send(port, projectId, version, CREATE_RESERVATION, null, fields)
                    : verify(projectId, version, CREATE_RESERVATION,
                            client.createWithNotification(port, projectId, fields, token));
            return creation(reply, projectId, request);
        } catch (BusinessRejection ex) {
            throw ex;
        } catch (ApiException ex) {
            throw new UnconfirmedCreation(ex);
        } catch (DataAccessException ex) {
            throw new UnconfirmedCreation(ApiException.databaseUnavailable(ex));
        }
    }

    /** 同一轮只复核一次发送目标，防止参与者被发往不同应用。任一失败不丢弃其他请求的结果。 */
    public List<ConcurrentCreation> createTogether(long projectId, int version, List<Create> requests) {
        if (requests.size() < 2 || requests.size() > 4) {
            throw ApiException.invalid("抢座需要 2 至 4 位顾客");
        }
        var batch = List.copyOf(requests);
        var fields = batch.stream().map(StudyRoomService::creationFields).toList();
        var first = batch.getFirst();
        var customers = new HashSet<String>();
        var ids = new HashSet<String>();
        for (var request : batch) {
            if (!customers.add(request.customerId()) || !ids.add(request.requestId())) {
                throw ApiException.invalid("抢座顾客和请求编号必须各不相同");
            }
            if (!first.seatId().equals(request.seatId()) || !first.date().equals(request.date())
                    || !first.startTime().equals(request.startTime()) || !first.endTime().equals(request.endTime())) {
                throw ApiException.invalid("抢座必须使用同一座位和时段");
            }
        }
        int port = integrations.studyRoomPort(projectId, version, CREATE_RESERVATION);
        var replies = client.createTogether(port, projectId, fields);
        return IntStream.range(0, batch.size()).mapToObj(i ->
                concurrentResult(projectId, version, batch.get(i), replies.get(i))).toList();
    }

    private static Map<String, String> creationFields(Create request) {
        StudyRoom.requireId(request.requestId());
        StudyRoom.requireId(request.customerId());
        StudyRoom.requireId(request.seatId());
        StudyRoom.requireSlot(request.date(), request.startTime(), request.endTime());
        return Map.of("requestId", request.requestId(), "customerId", request.customerId(), "seatId", request.seatId(),
                "date", request.date(), "startTime", request.startTime(), "endTime", request.endTime());
    }

    private ConcurrentCreation concurrentResult(long projectId, int version, Create request,
                                                 LearnerHttpClient.TimedReply timed) {
        Integer status = null;
        Reservation reservation = null;
        String code;
        try {
            var reply = verify(projectId, version, CREATE_RESERVATION, timed.reply());
            var result = creation(reply, projectId, request);
            status = reply.status();
            reservation = result.reservation();
            code = result.created() ? "CREATED" : "REPLAYED";
        } catch (BusinessRejection ex) {
            status = ex.status().value();
            code = ex.error().code();
        } catch (ApiException ex) {
            code = ex.error().code();
        } catch (DataAccessException ex) {
            code = "DATABASE_UNAVAILABLE";
        }
        return new ConcurrentCreation(request, status, code, reservation,
                timed.startedNanos(), timed.responseNanos(), timed.durationMs());
    }

    private Creation creation(LearnerHttpClient.Reply reply, long projectId, Create request) {
        var row = reservation(reply, projectId, request.customerId());
        boolean created = reply.status() == 201;
        // 首次创建必须确认成功。按原请求号重试时，已有预约可能已经取消。
        if (!request.requestId().equals(row.requestId()) || !request.seatId().equals(row.seatId())
                || !request.date().equals(row.date()) || !request.startTime().equals(row.startTime())
                || !request.endTime().equals(row.endTime()) || created && row.status() != Status.CONFIRMED) {
            throw invalidResponse();
        }
        return new Creation(created, row);
    }

    public Reservation get(long projectId, int version, String reservationId, String customerId) {
        return byId(projectId, version, QUERY_RESERVATION, reservationId, customerId);
    }

    public Reservation cancel(long projectId, int version, String reservationId, String customerId) {
        return byId(projectId, version, CANCEL_RESERVATION, reservationId, customerId);
    }

    private Reservation byId(long projectId, int version, StudyRoomAction action, String reservationId, String customerId) {
        StudyRoom.requireId(reservationId);
        StudyRoom.requireId(customerId);
        var reply = call(projectId, version, action, reservationId, Map.of("customerId", customerId));
        var row = reservation(reply, projectId, customerId);
        if (!reservationId.equals(row.reservationId()) || action == CANCEL_RESERVATION && row.status() != Status.CANCELLED) {
            throw invalidResponse();
        }
        return row;
    }

    private Reservation reservation(LearnerHttpClient.Reply reply, long projectId, String customerId) {
        var row = read(reply, Reservation.class);
        if (row.projectId() != projectId || !customerId.equals(row.customerId()) || !StudyRoom.validId(row.reservationId())
                || !StudyRoom.validId(row.requestId()) || !StudyRoom.validId(row.seatId())
                || !StudyRoom.validSlot(row.date(), row.startTime(), row.endTime())) {
            throw invalidResponse();
        }
        return row;
    }

    private LearnerHttpClient.Reply call(long projectId, int version, StudyRoomAction action,
                                         String reservationId, Map<String, String> fields) {
        int port = integrations.studyRoomPort(projectId, version, action);
        return send(port, projectId, version, action, reservationId, fields);
    }

    private LearnerHttpClient.Reply send(int port, long projectId, int version, StudyRoomAction action,
                                         String reservationId, Map<String, String> fields) {
        var reply = client.studyRoom(port, projectId, action, reservationId, fields);
        return verify(projectId, version, action, reply);
    }

    private LearnerHttpClient.Reply verify(long projectId, int version, StudyRoomAction action,
                                           LearnerHttpClient.Reply reply) {
        integrations.requireUnchanged(projectId, version);
        if (reply.failure() != null) {
            throw switch (reply.failure()) {
                case TIMEOUT -> new ApiException(HttpStatus.GATEWAY_TIMEOUT, "APPLICATION_TIMEOUT", switch (action) {
                    case CREATE_RESERVATION -> "学员应用响应超时，写入结果可能未知，请用原请求编号和相同参数重试";
                    case CANCEL_RESERVATION -> "学员应用响应超时，取消结果可能未知，请查询原预约状态";
                    case QUERY_AVAILABLE_SEATS, QUERY_RESERVATION -> "学员应用查询超时，请稍后重试";
                });
                case INTERRUPTED -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "INTEGRATION_CHECK_INTERRUPTED",
                        "学员应用调用已中断");
                case UNREACHABLE, HTTP_ERROR -> new ApiException(HttpStatus.BAD_GATEWAY, "APPLICATION_UNAVAILABLE",
                        "学员应用暂时不可用，请核对操作结果后重试");
                default -> invalidResponse();
            };
        }
        if (reply.status() != 200 && !(action == CREATE_RESERVATION && reply.status() == 201)) {
            throw rejection(reply, action);
        }
        return reply;
    }

    private static <T> T read(LearnerHttpClient.Reply reply, Class<T> type) {
        try {
            T result = LearnerHttpClient.JSON.readValue(reply.body(), type);
            if (result != null) {
                return result;
            }
        } catch (JacksonException ignored) {
            // 解析异常可能包含学员响应正文。
        }
        throw invalidResponse();
    }

    private static ApiException invalidResponse() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "INVALID_APPLICATION_RESPONSE", "学员应用响应与当前业务请求或协议不符");
    }

    private record Rejection(String code) {
    }

    /** 供自动验收区分已校验的业务拒绝与网络、接入等故障。 */
    public static final class BusinessRejection extends ApiException {
        private BusinessRejection(Reason reason) {
            super(reason.status, reason.name(), reason.message);
        }
    }

    private ApiException rejection(LearnerHttpClient.Reply reply, StudyRoomAction action) {
        var error = read(reply, Rejection.class);
        for (var reason : Reason.values()) {
            if (reason.name().equals(error.code()) && reason.status.value() == reply.status()
                    && reason.actions.contains(action)) {
                return new BusinessRejection(reason);
            }
        }
        return invalidResponse();
    }

    /** 只转发协议内允许的动作、状态码和错误码组合，不透传学员系统中的异常消息。 */
    private enum Reason {
        SEAT_NOT_FOUND(HttpStatus.NOT_FOUND, "座位不存在", CREATE_RESERVATION),
        SEAT_CONFLICT(HttpStatus.CONFLICT, "同一座位在该时段已有有效预约", CREATE_RESERVATION),
        REQUEST_ID_CONFLICT(HttpStatus.CONFLICT, "该请求编号已用于其他预约参数", CREATE_RESERVATION),
        RESERVATION_NOT_FOUND(HttpStatus.NOT_FOUND, "未找到该顾客的预约", QUERY_RESERVATION, CANCEL_RESERVATION),
        OUTSIDE_BUSINESS_HOURS(HttpStatus.UNPROCESSABLE_CONTENT, "所选时段不在营业时间内",
                QUERY_AVAILABLE_SEATS, CREATE_RESERVATION),
        OUTSIDE_BOOKING_WINDOW(HttpStatus.UNPROCESSABLE_CONTENT, "所选时段不在可预约范围内",
                QUERY_AVAILABLE_SEATS, CREATE_RESERVATION),
        CANCELLATION_TOO_LATE(HttpStatus.UNPROCESSABLE_CONTENT, "已超过该预约允许的取消时间", CANCEL_RESERVATION);

        private final HttpStatus status;
        private final String message;
        private final Set<StudyRoomAction> actions;

        Reason(HttpStatus status, String message, StudyRoomAction... actions) {
            this.status = status;
            this.message = message;
            this.actions = Set.of(actions);
        }
    }
}
