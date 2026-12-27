package com.devarena.incident;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import com.devarena.incident.IncidentReport.Attempt;
import com.devarena.integration.model.StudyRoom.Reservation;

/** 事实只从已校验的回执提取。排查建议不推断学员使用的存储、加锁方式或内部故障原因。 */
final class IncidentAnalysis {

    private IncidentAnalysis() {
    }

    static List<String> evidence(IncidentReport report) {
        var facts = new ArrayList<String>();
        var attempts = report.attempts();
        if (attempts.isEmpty()) {
            facts.add("没有记录到预约提交回执。");
        } else {
            String order = report.race() == null ? "按提交顺序" : "按参与者编号";
            String replies = attempts.stream().map(IncidentAnalysis::receipt).collect(Collectors.joining("、"));
            facts.add(order + "记录的结果为 " + replies + "。");
        }

        var created = attempts.stream().filter(Attempt::created).map(Attempt::reservation).toList();
        var first = created.isEmpty() ? null : created.getFirst();
        if (!attempts.isEmpty() && report.race() != null) {
            race(report, facts, created.size());
        } else if (!attempts.isEmpty() && report.notification() != null) {
            notification(report.notification(), first, facts);
        } else if (attempts.size() > 1) {
            long replayed = attempts.stream().filter(a -> Integer.valueOf(200).equals(a.httpStatus())).count();
            facts.add("同一请求收到 " + created.size() + " 次创建成功回执、" + replayed + " 次重放，共涉及 "
                    + reservationCount(report) + " 个预约号。");
        }

        if (report.queriedReservation() != null) {
            String result = report.queriedReservation().equals(first) ? "一致" : "不一致";
            facts.add("回查的预约与创建回执" + result + "，回查状态为 " + report.queriedReservation().status() + "。");
        }
        if (report.seatOccupied() != null) {
            facts.add(report.seatOccupied() ? "清理前，原座位未出现在空位列表中。" : "清理前，原座位仍在空位列表中。");
        }
        var cleanup = report.cleanup();
        switch (cleanup.status()) {
            case NOT_NEEDED -> facts.add("本轮没有需要自动清理的预约。");
            case VERIFIED -> facts.add("已核实取消 " + cleanup.verifiedCancelled() + " 笔预约，原座位恢复可选。");
            case REVIEW_REQUIRED -> facts.add("已核实取消 " + cleanup.verifiedCancelled() + " 笔预约，待核对请求 "
                    + cleanup.pending().size() + " 条，座位复查结果为 " + cleanup.seatCheck() + "。");
        }
        return List.copyOf(facts);
    }

    private static String receipt(Attempt attempt) {
        return (attempt.httpStatus() == null ? "回执未确认" : attempt.httpStatus()) + " " + attempt.code();
    }

    private static long reservationCount(IncidentReport report) {
        return report.attempts().stream().map(Attempt::reservation).filter(r -> r != null)
                .map(Reservation::reservationId).distinct().count();
    }

    private static void race(IncidentReport report, List<String> facts, int created) {
        var race = report.race();
        var overlap = race.overlapNanos() == null ? "无法确认请求是否重叠" : "共同在途 " + millis(race.overlapNanos());
        facts.add("参与者 " + race.participants() + " 人，" + overlap + "。");
        long conflicts = report.attempts().stream().filter(SeatRaceEvidence::conflict).count();
        var winner = race.winnerNumber() == null ? "未确认唯一获胜者" : "第 " + race.winnerNumber() + " 位顾客预约成功";
        facts.add("创建成功 " + created + " 人，座位冲突 " + conflicts + " 人，" + winner + "。");
    }

    private static void notification(NotificationEvidence notice, Reservation first, List<String> facts) {
        if (notice.receivedNanos() == null) {
            facts.add("模拟服务没有记录到本轮有效通知。");
            return;
        }
        if (notice.deliveredNanos() == null) {
            facts.add("已收到通知，缺少送达回执。");
            return;
        }
        facts.add("通知设定延迟 " + notice.delayMs() + " 毫秒，实测 " + notice.actualDelayMs() + " 毫秒。");
        if (first == null) {
            facts.add("缺少已核实的创建回执，无法仅凭通知判断预约归属。");
            return;
        }
        String same = notice.reservationId().equals(first.reservationId()) ? "一致" : "不一致";
        facts.add("通知中的预约号与创建回执" + same + "。本轮确认创建用时 " + millis(notice.confirmedNanos())
                + "，通知在第 " + millis(notice.deliveredNanos()) + "送达。");
        if (notice.reservationDuringDelay() != null) {
            String state = first.equals(notice.reservationDuringDelay()) ? "一致" : "不一致";
            facts.add("第 " + millis(notice.checkedNanos()) + "完成回查，等待期间的预约与创建回执" + state + "。");
        } else {
            facts.add("通知送达前未取得可核对的预约查询结果。");
        }
    }

    private static String millis(long nanos) {
        return BigDecimal.valueOf(nanos, 6).stripTrailingZeros().toPlainString() + " 毫秒";
    }

    static String advice(IncidentReport report) {
        return switch (report.code()) {
            case "DUPLICATE_CREATION" -> reservationCount(report) > 1
                    ? "同一请求对应多个预约号。核对项目和请求号的去重记录与写入时机，逐笔确认预约状态。"
                    : "相同预约号重复返回 201。核对去重分支的响应，重放应返回 200 和原预约。";
            case "REPLAY_MISMATCH" -> "逐字段对比首次创建与重放回执，核对请求号关联的预约、顾客及原时段。";
            case "MULTIPLE_CREATIONS" -> "同一座位时段出现多份创建成功回执。核对占座检查与写入能否保证只有一人成功。";
            case "NO_CONCURRENT_WINDOW" -> "检查请求是否被串行处理。确认请求时间有交集后再判断并发结果。";
            case "EXPECTED_SEAT_CONFLICT" -> "核对未获座顾客的业务错误，座位冲突应返回 409 和 SEAT_CONFLICT。";
            case "NO_WINNER" -> "所有顾客都收到冲突而座位仍可选。对比冲突判断和空位查询使用的座位、日期及时段。";
            case "NO_AVAILABLE_SEAT", "SEAT_TAKEN" -> "核对演练时段的可用座位，排除其他顾客占用后再测，保留他人的预约。";
            case "NOTIFICATION_NOT_OBSERVED" -> "核对学员应用的通知端口、本轮临时请求头和预约字段，确认首次创建后已异步发出通知。";
            case "NOTIFICATION_DELAY_UNVERIFIED", "NOTIFICATION_INTERRUPTED", "NOTIFICATION_SESSION_NOT_FOUND" ->
                    "检查模拟服务和回执是否完整，确认通知送达时演练会话仍然有效。";
            case "NOTIFICATION_MISMATCH" -> "对照创建回执核对通知中的预约号，检查异步任务是否取错了预约。";
            case "CONFIRMATION_AFTER_NOTIFICATION" -> "检查创建响应是否在等待通知送达。让预约可查后及时返回，再单独处理通知结果。";
            case "NOTIFICATION_WINDOW_MISSED" -> "检查查询耗时和通知延迟，确保送达前能完成一次独立回查。";
            case "PENDING_RESERVATION_MISMATCH" -> "核对通知等待期间可查询的预约状态，检查确认结果是否提前发生了变化。";
            case "UNEXPECTED_REPLAY" -> "新请求收到重放回执。核对请求号的生成及项目隔离，不要取消归属未确认的预约。";
            case "SEAT_STILL_AVAILABLE" -> "核对空位查询是否排除了同一时段已确认预约占用的座位。";
            case "RESERVATION_MISMATCH", "RESERVATION_NOT_FOUND" -> "按原顾客和预约编号回查，对比创建回执与查询结果的归属、时段和状态。";
            case "SEAT_CONFLICT", "REQUEST_ID_CONFLICT" -> "对照原请求编号和参数，检查是否将同一请求的重放误判为新预约冲突。";
            case "APPLICATION_TIMEOUT", "INCIDENT_TIMEOUT" -> "对照各次请求耗时和接入超时。写入结果未知时先按原请求编号查证。";
            case "INVALID_APPLICATION_RESPONSE" -> "按自习室接入契约核对响应状态码、字段类型及预约归属。";
            case "APPLICATION_UNAVAILABLE", "INTEGRATION_NOT_CONNECTED", "INTEGRATION_RECHECK_REQUIRED" ->
                    "确认学员应用在线并复核清单。如重新检查连接，请使用新的接入版本重新验收。";
            default -> "查看该次演练的业务回执和清理明细，按结果代码核对接入状态与预约规则，再决定是否复测。";
        };
    }
}
